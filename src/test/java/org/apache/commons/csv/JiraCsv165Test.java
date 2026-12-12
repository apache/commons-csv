/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */

package org.apache.commons.csv;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.io.StringWriter;
import java.sql.SQLException;
import java.sql.Types;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Spliterator;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.apache.commons.csv.CleanupTestSupport.TestWriter;
import org.apache.commons.lang3.StringUtils;
import org.h2.tools.SimpleResultSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests <a href="https://issues.apache.org/jira/browse/CSV-165">CSV-165</a> quoting of empty first fields.
 */
class JiraCsv165Test {

    /**
     * Checks the same record through both format methods and each printer overload, including an iterable of unknown size.
     *
     * @param format The format without headers.
     * @param expected The expected output without the record separator.
     * @param values The reusable field values.
     * @throws IOException If printing fails.
     */
    private static void assertRecord(final CSVFormat format, final String expected, final Object... values) throws IOException {
        assertEquals(expected, format.format(values));
        final String record = expected + Objects.toString(format.getRecordSeparator(), "");
        final StringWriter out = new StringWriter();
        format.printRecord(out, values);
        assertEquals(record, out.toString());
        final Iterable<Object> iterable = () -> Arrays.asList(values).iterator();
        try (CSVPrinter printer = format.print(out);
                Stream<Object> sequential = Arrays.stream(values);
                Stream<Object> parallel = Arrays.stream(values).parallel()) {
            printer.printRecord(values);
            printer.printRecord(iterable);
            printer.printRecord(sequential);
            printer.printRecord(parallel);
            assertEquals(4, printer.getRecordCount());
        }
        assertEquals(StringUtils.repeat(record, 5), out.toString());
    }

    /**
     * Waits for the other stream worker and fails the test if it stalls.
     *
     * @param latch The event to await.
     */
    private static void await(final CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    /**
     * Prints a stream directly or through a single-use iterable that exposes both forms of traversal.
     *
     * <p>
     * Delegating {@link Iterable#spliterator()} to the stream preserves bulk traversal on every supported JDK. Polling the iterator can buffer a whole
     * nested stream before the printer sees its first value.
     * </p>
     *
     * @param <T> The field type.
     * @param printer The destination.
     * @param values The fields to print.
     * @param iterable Whether to use the iterable overload.
     * @throws IOException If printing fails.
     */
    private static <T> void printRecord(final CSVPrinter printer, final Stream<T> values, final boolean iterable) throws IOException {
        if (iterable) {
            printer.printRecord(new Iterable<T>() {
                @Override
                public Iterator<T> iterator() {
                    return values.iterator();
                }

                @Override
                public Spliterator<T> spliterator() {
                    return values.spliterator();
                }
            });
        } else {
            printer.printRecord(values);
        }
    }

    /**
     * Tests zero, one, and several fields, including the four empty fields reported in CSV-165.
     *
     * @throws IOException If printing or parsing fails.
     */
    @Test
    void testEmptyRecords() throws IOException {
        assertRecord(CSVFormat.DEFAULT, "");
        assertRecord(CSVFormat.DEFAULT, "\"\"", "");
        assertRecord(CSVFormat.DEFAULT, "\"\"", (Object) null);
        assertRecord(CSVFormat.DEFAULT, ",", "", "");
        assertRecord(CSVFormat.DEFAULT, ",,", null, "", null);
        assertRecord(CSVFormat.RFC4180, ",,,", "", "", "", "");
        assertRecord(CSVFormat.RFC4180, ",\"a,b\",,\"c\"\"d\"", "", "a,b", "", "c\"d");
        try (CSVParser parser = CSVParser.parse(CSVFormat.RFC4180.format("", "", "", ""), CSVFormat.RFC4180)) {
            final List<CSVRecord> records = parser.getRecords();
            assertEquals(1, records.size());
            assertEquals(Arrays.asList("", "", "", ""), records.get(0).toList());
        }
    }

    /**
     * Tests that a failed first delimiter stops the stream and leaves no pending field in the next record.
     *
     * @param iterable Whether to use the iterable overload.
     * @throws IOException If an unexpected I/O error occurs.
     */
    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void testFailedDelimiterWrite(final boolean iterable) throws IOException {
        final TestWriter out = new TestWriter();
        out.writeFailure = new IOException("Failed to write delimiter");
        final AtomicInteger generated = new AtomicInteger();
        try (CSVPrinter printer = CSVFormat.DEFAULT.print(out);
                Stream<String> values = Stream.of(Arrays.asList("", "a", "b")).flatMap(row -> row.stream().peek(value -> generated.incrementAndGet()))) {
            assertSame(out.writeFailure, assertThrows(IOException.class, () -> printRecord(printer, values, iterable)));
            assertEquals(2, generated.get(), "The first write is the delimiter before the second field.");
            assertEquals(0, printer.getRecordCount());
            out.writeFailure = null;
            printer.printRecord("next");
            assertEquals("next\r\n", out.text.toString());
            assertEquals(1, printer.getRecordCount());
        }
    }

    /**
     * Tests that a failed parallel stream cannot write to the printer after the call returns.
     *
     * @param writing Whether to pause the first field inside the printer or before the stream delivers it.
     * @throws Exception If printing or coordinating the workers fails.
     */
    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void testFailedParallelStream(final boolean writing) throws Exception {
        final CountDownLatch paused = new CountDownLatch(1);
        final CountDownLatch failing = new CountDownLatch(1);
        final CountDownLatch resume = new CountDownLatch(1);
        final Object first = new Object() {
            @Override
            public String toString() {
                if (writing) {
                    paused.countDown();
                    await(resume);
                }
                return "first";
            }
        };
        final StringWriter out = new StringWriter();
        final ForkJoinPool pool = new ForkJoinPool(2);
        try (CSVPrinter printer = CSVFormat.DEFAULT.print(out)) {
            final Future<?> attempt = pool.submit(() -> {
                try (Stream<Object> values = Stream.of(first, "fail").parallel().map(value -> {
                    if (value == first) {
                        if (!writing) {
                            paused.countDown();
                            await(resume);
                        }
                        return value;
                    }
                    await(paused);
                    failing.countDown();
                    throw new IllegalStateException("Second field failed");
                })) {
                    assertThrows(IllegalStateException.class, () -> printer.printRecord(values));
                }
            });
            await(failing);
            if (writing) {
                // A field already being written must finish before the printer is released.
                assertThrows(TimeoutException.class, () -> attempt.get(100, TimeUnit.MILLISECONDS));
                resume.countDown();
            }
            attempt.get(5, TimeUnit.SECONDS);
            assertEquals(0, printer.getRecordCount());
            if (writing) {
                printer.println();
            }
            printer.printRecord("next");
            resume.countDown();
            pool.shutdown();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
            assertEquals(writing ? "first\r\nnext\r\n" : "next\r\n", out.toString());
            assertEquals(1, printer.getRecordCount());
        } finally {
            resume.countDown();
            pool.shutdownNow();
        }
    }

    /**
     * Tests that a failed attempt to quote a single empty field neither counts the record nor affects the next one.
     *
     * @throws IOException If an unexpected I/O error occurs.
     */
    @Test
    void testFailedSingletonWrite() throws IOException {
        final TestWriter out = new TestWriter();
        out.writeFailure = new IOException("Failed to write quotes");
        try (CSVPrinter printer = CSVFormat.DEFAULT.print(out)) {
            assertSame(out.writeFailure, assertThrows(IOException.class, () -> printer.printRecord("")));
            assertEquals(0, printer.getRecordCount());
            out.writeFailure = null;
            printer.printRecord("");
            assertEquals("\"\"\r\n", out.text.toString());
            assertEquals(1, printer.getRecordCount());
        }
    }

    /**
     * Tests that a failure fetching the second field discards the deferred first field before the next call.
     *
     * @throws IOException If printing fails.
     */
    @Test
    void testFailedStreamAfterEmptyField() throws IOException {
        final StringWriter out = new StringWriter();
        final IllegalStateException failure = new IllegalStateException("Missing second value");
        try (CSVPrinter printer = CSVFormat.DEFAULT.print(out);
                Stream<String> values = Stream.concat(Stream.of(""), Stream.generate(() -> {
                    throw failure;
                }))) {
            assertSame(failure, assertThrows(IllegalStateException.class, () -> printer.printRecord(values)));
            assertEquals(0, printer.getRecordCount());
            printer.printRecord("next");
            assertEquals("next\r\n", out.toString());
            assertEquals(1, printer.getRecordCount());
        }
    }

    /**
     * Tests that a header comment without column names precedes the formatted record and that the trailing delimiter is retained.
     */
    @Test
    void testFormatHeaderComment() {
        final CSVFormat format = CSVFormat.DEFAULT.builder().setCommentMarker('#').setHeaderComments("note").setTrailingDelimiter(true).get();
        assertEquals("# note\r\n,x,", format.format("", "x"));
    }

    /**
     * Tests that a short first read does not reduce the remaining unquoted field to single-character reads.
     *
     * @throws IOException If closing the reader fails.
     */
    @Test
    void testFormatReaderAfterShortRead() throws IOException {
        final CSVFormat format = CSVFormat.DEFAULT.builder().setQuote(null).get();
        final String value = StringUtils.repeat('x', 4096);
        final AtomicInteger reads = new AtomicInteger();
        try (Reader reader = new StringReader(value) {
            @Override
            public int read(final char[] buffer, final int offset, final int length) throws IOException {
                return super.read(buffer, offset, reads.incrementAndGet() == 1 ? Math.min(1, length) : length);
            }
        }) {
            assertEquals("," + value, format.format("", reader));
            assertTrue(reads.get() < value.length(), "The printer should resume bulk reads.");
        }
    }

    /**
     * Tests that readers and character sequences escape multi-character delimiters alike after an empty first field, including adjacent matches and
     * a partial match.
     *
     * @throws IOException If printing fails.
     */
    @Test
    void testFormatReaderWithEscapes() throws IOException {
        final CSVFormat format = CSVFormat.DEFAULT.builder().setDelimiter("||").setQuote(null).setEscape('!').get();
        assertEquals("||a!|!|b", format.format("", "a||b"));
        assertEquals("||a!|!|b", format.format("", new StringReader("a||b")));
        final CSVFormat brackets = format.builder().setDelimiter("[|]").get();
        final String value = "a[|][|]b[|x";
        final String expected = "[|]a![!|!]![!|!]b[|x";
        assertRecord(brackets, expected, "", new StringBuilder(value));
        assertEquals(expected, brackets.format("", new StringReader(value)));
    }

    /**
     * Tests that headers and nested records make independent quoting decisions.
     *
     * @throws IOException If printing fails.
     */
    @Test
    void testHeaderAndNestedRecords() throws IOException {
        final CSVFormat format = CSVFormat.DEFAULT.builder().setHeader("", "name").setRecordSeparator('\n').get();
        final StringWriter out = new StringWriter();
        try (CSVPrinter printer = format.print(out)) {
            printer.printRecords(new Object[] { "", "a" }, Arrays.asList("", "b"), "", new Object[0]);
            assertEquals(5, printer.getRecordCount());
        }
        assertEquals(",name\n,a\n,b\n\"\"\n\n", out.toString());
        assertEquals(",name\n,c", format.format("", "c"));
    }

    /**
     * Tests immediate output, continuation of a started record, and starting a new record after an explicit line break.
     *
     * @throws IOException If printing fails.
     */
    @Test
    void testIncrementalPrinting() throws IOException {
        final StringWriter out = new StringWriter();
        try (CSVPrinter printer = CSVFormat.DEFAULT.print(out)) {
            printer.print("");
            assertEquals("\"\"", out.toString());
            printer.printRecord("", "x");
            printer.print("a");
            printer.printRecord("");
            printer.print("");
            printer.println();
            printer.printRecord("", "b");
            assertEquals(3, printer.getRecordCount());
        }
        assertEquals("\"\",,x\r\na,\r\n\"\"\r\n,b\r\n", out.toString());
        final StringBuilder direct = new StringBuilder();
        CSVFormat.DEFAULT.print(null, direct, true);
        assertEquals("\"\"", direct.toString());
    }

    /**
     * Tests that JDBC column labels and rows follow the same rules as other records.
     *
     * @throws IOException If printing fails.
     * @throws SQLException If accessing the result set fails.
     */
    @Test
    void testJdbcHeadersAndRows() throws IOException, SQLException {
        final StringWriter out = new StringWriter();
        try (SimpleResultSet rows = new SimpleResultSet(); CSVPrinter printer = CSVFormat.DEFAULT.print(out)) {
            rows.addColumn("", Types.VARCHAR, 10, 0);
            rows.addColumn("name", Types.VARCHAR, 10, 0);
            rows.addRow("", "a");
            rows.addRow(null, "b");
            printer.printRecords(rows, true);
            assertEquals(2, printer.getRecordCount());
        }
        assertEquals(",name\r\n,a\r\n,b\r\n", out.toString());
    }

    /**
     * Tests normalization before quoting, including null markers and non-string values.
     *
     * @throws IOException If printing fails.
     */
    @Test
    void testNormalizedEmptyValues() throws IOException {
        final CSVFormat format = CSVFormat.DEFAULT.builder().setTrim(true).setQuoteMode(QuoteMode.MINIMAL).setNullString(" ").get();
        assertRecord(format, ",a", " \t ", "a");
        assertRecord(format, ",a", new StringBuilder(" "), "a");
        assertRecord(format, ",a", null, "a");
        assertRecord(format, "\"\"", " ");
        assertRecord(format, "\"\"", (Object) null);
        assertRecord(CSVFormat.DEFAULT, ",a", new StringBuilder(), "a");
        assertRecord(CSVFormat.DEFAULT, "\" \",a", " ", "a");
        assertRecord(CSVFormat.DEFAULT.builder().setNullString("").get(), ",a", null, "a");
        assertRecord(CSVFormat.DEFAULT.builder().setNullString("NULL").get(), "NULL,a", null, "a");
        final AtomicBoolean converted = new AtomicBoolean();
        final Object empty = new Object() {
            @Override
            public String toString() {
                assertFalse(converted.getAndSet(true), "Convert the first value only once.");
                return "";
            }
        };
        assertEquals(",a", CSVFormat.DEFAULT.format(empty, "a"));
        assertTrue(converted.get());
    }

    /**
     * Tests that disabling the record separator does not affect the number of fields or their quoting.
     *
     * @throws IOException If printing fails.
     */
    @Test
    void testNoRecordSeparator() throws IOException {
        final CSVFormat format = CSVFormat.DEFAULT.builder().setRecordSeparator(null).get();
        assertRecord(format, "\"\"", "");
        assertRecord(format, ",a", "", "a");
    }

    /**
     * Tests that a null stream is rejected without writing or counting an empty record.
     *
     * @throws IOException If printing fails.
     */
    @Test
    void testNullStream() throws IOException {
        final StringWriter out = new StringWriter();
        try (CSVPrinter printer = CSVFormat.DEFAULT.print(out)) {
            assertThrows(NullPointerException.class, () -> printer.printRecord((Stream<?>) null));
            assertEquals(0, printer.getRecordCount());
            printer.printRecord("", "next");
            assertEquals(1, printer.getRecordCount());
        }
        assertEquals(",next\r\n", out.toString());
    }

    /**
     * Tests the default quoting policy of each predefined format.
     *
     * @param predefined The predefined format to test.
     * @throws IOException If printing fails.
     */
    @ParameterizedTest
    @EnumSource(CSVFormat.Predefined.class)
    void testPredefinedFormats(final CSVFormat.Predefined predefined) throws IOException {
        final CSVFormat format = predefined.getFormat();
        final String delimiter = format.getDelimiterString();
        if (predefined == CSVFormat.Predefined.PostgreSQLCsv) {
            assertRecord(format, "\"\",\"a\"", "", "a");
            assertRecord(format, ",\"a\"", null, "a");
        } else {
            assertRecord(format, delimiter + "a", "", "a");
            assertRecord(format, (format.isNullStringSet() ? format.getNullString() : "") + delimiter + "a", null, "a");
        }
    }

    /**
     * Tests quote and escape policies that distinguish nulls, strings, and numbers.
     *
     * @throws IOException If printing fails.
     */
    @Test
    void testQuoteModes() throws IOException {
        for (final QuoteMode mode : Arrays.asList(QuoteMode.ALL, QuoteMode.ALL_NON_NULL, QuoteMode.NON_NUMERIC)) {
            final CSVFormat format = CSVFormat.DEFAULT.builder().setQuoteMode(mode).get();
            final String number = mode == QuoteMode.NON_NUMERIC ? "1" : "\"1\"";
            assertRecord(format, "\"\"," + number, "", 1);
            assertRecord(format, "," + number, null, 1);
        }
        assertRecord(CSVFormat.DEFAULT.builder().setQuoteMode(QuoteMode.NONE).setEscape('!').get(), ",a!,b", "", "a,b");
        assertRecord(CSVFormat.DEFAULT.builder().setQuote(null).get(), ",a", "", "a");
        assertRecord(CSVFormat.DEFAULT.builder().setQuote(null).get(), "", "");
    }

    /**
     * Tests that the printer reads each field before the stream reuses its buffer for the next field.
     *
     * @param iterable Whether to use the iterable overload.
     * @throws IOException If printing fails.
     */
    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void testReusedStreamBuffer(final boolean iterable) throws IOException {
        final StringWriter out = new StringWriter();
        final StringBuilder buffer = new StringBuilder();
        try (CSVPrinter printer = CSVFormat.DEFAULT.print(out);
                Stream<StringBuilder> values = Stream.of(Arrays.asList("", "x", "y,z")).flatMap(row -> row.stream().map(value -> {
                    buffer.setLength(0);
                    return buffer.append(value);
                }))) {
            printRecord(printer, values, iterable);
        }
        assertEquals(",x,\"y,z\"\r\n", out.toString());
    }

    /**
     * Tests that character and binary streams keep their own quoting rules and are consumed while available.
     *
     * @param iterable Whether to use the iterable overload.
     * @throws IOException If printing fails.
     */
    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void testStreamedValues(final boolean iterable) throws IOException {
        final StringWriter out = new StringWriter();
        final AtomicBoolean closed = new AtomicBoolean();
        try (CSVPrinter printer = CSVFormat.DEFAULT.print(out);
                Stream<StringReader> values = Stream.of("", "a").flatMap(value -> {
                    final StringReader reader = new StringReader(value);
                    return Stream.of(reader).onClose(reader::close);
                }).onClose(() -> closed.set(true))) {
            printRecord(printer, values, iterable);
            assertFalse(closed.get());
            printer.printRecord(new ByteArrayInputStream(new byte[0]), "b");
            printer.printRecord("", new StringReader("c"));
        }
        assertTrue(closed.get());
        assertEquals("\"\",\"a\"\r\n\"\",b\r\n,\"c\"\r\n", out.toString());
    }

    /**
     * Tests a custom quote, a multi-character delimiter, and a trailing delimiter.
     *
     * @throws IOException If printing or parsing fails.
     */
    @Test
    void testTrailingDelimiter() throws IOException {
        final CSVFormat format = CSVFormat.DEFAULT.builder().setQuote('\'').setDelimiter("||").setTrailingDelimiter(true).get();
        assertRecord(format, "''||", "");
        assertRecord(format, "||'a||b'||||", "", "a||b", "");
        assertRecord(format, "||'a|'||'b\u2003'||", "", "a|", "b\u2003");
        try (CSVParser parser = CSVParser.parse(format.format("", "a||b", ""), format)) {
            assertEquals(Arrays.asList("", "a||b", ""), parser.getRecords().get(0).toList());
        }
    }
}
