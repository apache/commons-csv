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

import static org.apache.commons.csv.CleanupTestSupport.assertOutcome;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.sql.Blob;
import java.sql.Clob;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.Base64;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.apache.commons.csv.CleanupTestSupport.Failure;
import org.apache.commons.csv.CleanupTestSupport.TestInputStream;
import org.apache.commons.csv.CleanupTestSupport.TestReader;
import org.apache.commons.csv.CleanupTestSupport.TestWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests cleanup of JDBC LOB streams and the Base64 encoder used for binary values.
 */
class CSVPrintingCleanupTest {
    /**
     * A single LOB row with observable acquisition and stream ownership.
     */
    private static final class LobRow {
        final TestReader reader = new TestReader("text");
        final TestInputStream input;
        final AtomicBoolean resultSetClosed = new AtomicBoolean();
        SQLException acquisitionFailure;
        boolean nullStream;
        int acquisitions;

        LobRow() {
            this(new byte[] {1, 2, 3});
        }

        LobRow(final byte[] bytes) {
            input = new TestInputStream(bytes);
        }

        ResultSet resultSet(final boolean blob) {
            final Object lob = Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {blob ? Blob.class : Clob.class}, (proxy, method, args) -> {
                if ("getBinaryStream".equals(method.getName()) || "getCharacterStream".equals(method.getName())) {
                    acquisitions++;
                    if (acquisitionFailure != null) {
                        throw acquisitionFailure;
                    }
                    return nullStream ? null : blob ? input : reader;
                }
                throw new UnsupportedOperationException(method.getName());
            });
            final ResultSetMetaData metadata = (ResultSetMetaData) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {ResultSetMetaData.class}, (proxy, method, args) -> {
                    if ("getColumnCount".equals(method.getName())) {
                        return 1;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
            final AtomicBoolean first = new AtomicBoolean(true);
            return (ResultSet) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {ResultSet.class}, (proxy, method, args) -> {
                switch (method.getName()) {
                case "next":
                    return first.getAndSet(false);
                case "getMetaData":
                    return metadata;
                case "getObject":
                    return lob;
                case "close":
                    resultSetClosed.set(true);
                    return null;
                default:
                    throw new UnsupportedOperationException(method.getName());
                }
            });
        }
    }

    static Stream<Arguments> failures() {
        return Stream.of(false, true).flatMap(flag -> Stream.of(Failure.NONE, Failure.IO, Failure.RUNTIME, Failure.ERROR, Failure.NO_SUPPRESSION)
            .flatMap(primary -> Stream.of(Failure.NONE, Failure.IO, Failure.RUNTIME, Failure.ERROR).map(cleanup -> Arguments.of(flag, primary, cleanup))));
    }

    static Stream<Arguments> padding() {
        return Stream.of(false, true).flatMap(quote -> Stream.of(false, true).flatMap(newRecord ->
            IntStream.of(0, 1, 2, 3, 4, 5, 6, 8191, 8192, 8193).boxed()
                .flatMap(length -> Stream.of(1, 2, 8192).map(chunk -> Arguments.of(quote, newRecord, length, chunk)))));
    }

    static Stream<Arguments> outputFailures() {
        return Stream.of(false, true).flatMap(blob -> Stream.of(Failure.IO, Failure.RUNTIME, Failure.ERROR, Failure.NO_SUPPRESSION)
            .flatMap(failure -> Stream.of(false, true).map(same -> Arguments.of(blob, failure, same))));
    }

    static Stream<Arguments> sameFailures() {
        return Stream.of(false, true).flatMap(flag -> Stream.of(Failure.IO, Failure.RUNTIME, Failure.ERROR, Failure.NO_SUPPRESSION)
            .map(failure -> Arguments.of(flag, failure)));
    }

    @ParameterizedTest
    @MethodSource("failures")
    void testBase64Failures(final boolean quoted, final Failure primaryType, final Failure cleanupType) throws IOException {
        final Throwable primary = primaryType.create();
        final Throwable cleanup = cleanupType.create();
        final TestInputStream input = new TestInputStream(new byte[] {1});
        input.chunkSize = 1;
        input.failAfterReads = 1;
        input.readFailure = primary;
        final TestWriter output = new TestWriter();
        output.writeFailure = cleanup;
        output.failAfterWrites = quoted ? 1 : 0;
        final CSVFormat format = CSVFormat.DEFAULT.builder().setQuote(quoted ? '"' : null).get();
        assertOutcome(primary != null ? primary : cleanup, () -> format.print(input, output, true));
        if (primary != null) {
            assertArrayEquals(cleanup != null && primaryType != Failure.NO_SUPPRESSION ? new Throwable[] {cleanup} : new Throwable[0], primary.getSuppressed());
        }
        assertEquals(0, input.closeCount);
        assertEquals(0, output.closeCount);
        if (cleanup == null) {
            // Pending bytes are finalized after a read failure, but the closing quote is only written on success.
            assertEquals((quoted ? "\"" : "") + "AQ==" + (quoted && primary == null ? "\"" : ""), output.text.toString());
        } else {
            assertEquals(quoted ? 2 : 1, output.writes, "Finalization must attempt to write the pending byte");
        }
    }

    @ParameterizedTest
    @MethodSource("padding")
    void testBase64PaddingAndOwnership(final boolean quoted, final boolean newRecord, final int length, final int chunk) throws IOException {
        final byte[] bytes = new byte[length];
        for (int i = 0; i < length; i++) {
            bytes[i] = (byte) (i + 1);
        }
        final TestInputStream input = new TestInputStream(bytes);
        input.chunkSize = chunk;
        final TestWriter output = new TestWriter();
        final CSVFormat format = CSVFormat.DEFAULT.builder().setQuote(quoted ? '"' : null).get();
        format.print(input, output, newRecord);
        final String quote = quoted ? "\"" : "";
        assertEquals((newRecord ? "" : ",") + quote + Base64.getEncoder().encodeToString(bytes) + quote, output.text.toString());
        assertEquals(0, input.closeCount);
        assertEquals(0, output.closeCount);
    }

    @ParameterizedTest
    @MethodSource("sameFailures")
    void testBase64SameReadAndFinalizationFailure(final boolean quoted, final Failure failureType) throws IOException {
        final Throwable failure = failureType.create();
        final TestInputStream input = new TestInputStream(new byte[] {1});
        input.chunkSize = 1;
        input.failAfterReads = 1;
        input.readFailure = failure;
        final TestWriter output = new TestWriter();
        output.writeFailure = failure;
        output.failAfterWrites = quoted ? 1 : 0;
        final CSVFormat format = CSVFormat.DEFAULT.builder().setQuote(quoted ? '"' : null).get();
        assertOutcome(failure, () -> format.print(input, output, true));
        assertArrayEquals(new Throwable[0], failure.getSuppressed());
        assertEquals(quoted ? 2 : 1, output.writes, "Finalization must still be attempted for identical or suppression-disabled failures");
        assertEquals(0, input.closeCount);
        assertEquals(0, output.closeCount);
    }

    @Test
    void testBase64SameWriteAndFinalizationFailure() throws IOException {
        final TestInputStream input = new TestInputStream(new byte[] {1, 2, 3});
        input.chunkSize = 1;
        final TestWriter output = new TestWriter();
        output.writeFailure = new IOException("persistent output failure");
        final CSVFormat format = CSVFormat.DEFAULT.builder().setQuote(null).get();
        assertOutcome(output.writeFailure, () -> format.print(input, output, true));
        assertArrayEquals(new Throwable[0], output.writeFailure.getSuppressed());
        assertEquals(2, output.writes);
        assertEquals(0, input.closeCount);
        assertEquals(0, output.closeCount);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testBlobFinalizationFailurePreservesCloseFailure(final boolean sameFailure) throws IOException {
        final LobRow row = new LobRow(new byte[] {1});
        final IOException failure = new IOException("Base64 finalization");
        row.input.closeFailure = sameFailure ? failure : new AssertionError("Blob stream close");
        final TestWriter output = new TestWriter();
        output.writeFailure = failure;
        try (CSVPrinter printer = new CSVPrinter(output, CSVFormat.DEFAULT.builder().setQuote(null).get())) {
            assertOutcome(failure, () -> printer.printRecords(row.resultSet(true)));
            assertArrayEquals(sameFailure ? new Throwable[0] : new Throwable[] {row.input.closeFailure}, failure.getSuppressed());
            assertEquals(2, row.input.reads, "Copying must reach EOF before finalization fails");
            assertEquals(1, output.writes, "Finalization must attempt to write the pending byte");
            assertEquals(1, row.input.closeCount);
            assertEquals(0, output.closeCount);
            assertEquals(0, printer.getRecordCount());
            assertFalse(row.resultSetClosed.get());
        }
        assertEquals(1, output.closeCount);
        assertEquals(1, row.input.closeCount);
        assertEquals(1, row.acquisitions);
    }

    @ParameterizedTest
    @MethodSource("sameFailures")
    void testBlobReadFailurePreservesBothCleanupFailures(final boolean sameCloseFailure, final Failure failureType) throws IOException {
        final LobRow row = new LobRow();
        final Throwable failure = failureType.create();
        row.input.chunkSize = 1;
        row.input.failAfterReads = 1;
        row.input.readFailure = failure;
        row.input.closeFailure = sameCloseFailure ? failure : new IOException("Blob stream close");
        final TestWriter output = new TestWriter();
        output.writeFailure = new AssertionError("Base64 finalization");
        try (CSVPrinter printer = new CSVPrinter(output, CSVFormat.DEFAULT.builder().setQuote(null).get())) {
            assertOutcome(failure, () -> printer.printRecords(row.resultSet(true)));
            final Throwable[] suppressed;
            if (failureType == Failure.NO_SUPPRESSION) {
                suppressed = new Throwable[0];
            } else {
                suppressed = sameCloseFailure ? new Throwable[] {output.writeFailure} : new Throwable[] {output.writeFailure, row.input.closeFailure};
            }
            assertArrayEquals(suppressed, failure.getSuppressed());
            assertEquals(2, row.input.reads, "The read failure must leave one pending byte in the encoder");
            assertEquals(1, output.writes, "Finalization must still be attempted after the read failure");
            assertEquals(1, row.input.closeCount);
            assertEquals(0, output.closeCount);
            assertEquals(0, printer.getRecordCount());
            assertFalse(row.resultSetClosed.get());
        }
        assertEquals(1, output.closeCount);
        assertEquals(1, row.input.closeCount);
        assertEquals(1, row.acquisitions);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testLobAcquisitionFailure(final boolean blob) throws IOException {
        final LobRow row = new LobRow();
        row.acquisitionFailure = new SQLException("acquisition");
        try (CSVPrinter printer = new CSVPrinter(new StringBuilder(), CSVFormat.DEFAULT)) {
            assertSame(row.acquisitionFailure, assertThrows(SQLException.class, () -> printer.printRecords(row.resultSet(blob))));
            assertEquals(0, printer.getRecordCount());
        }
        assertEquals(1, row.acquisitions);
        assertEquals(0, row.input.closeCount);
        assertEquals(0, row.reader.closeCount);
        assertFalse(row.resultSetClosed.get());
    }

    @ParameterizedTest
    @MethodSource("failures")
    void testLobFailures(final boolean blob, final Failure primaryType, final Failure cleanupType) throws IOException {
        final LobRow row = new LobRow();
        final Throwable primary = primaryType.create();
        final Throwable cleanup = cleanupType.create();
        row.input.readFailure = primary;
        row.reader.readFailure = primary;
        row.input.closeFailure = cleanup;
        row.reader.closeFailure = cleanup;
        try (CSVPrinter printer = new CSVPrinter(new StringBuilder(), CSVFormat.DEFAULT)) {
            assertOutcome(primary != null ? primary : cleanup, () -> printer.printRecords(row.resultSet(blob)));
            assertEquals(primary == null && cleanup == null ? 1 : 0, printer.getRecordCount());
        }
        assertEquals(1, row.acquisitions);
        assertEquals(blob ? 1 : 0, row.input.closeCount);
        assertEquals(blob ? 0 : 1, row.reader.closeCount);
        assertFalse(row.resultSetClosed.get());
        if (primary != null) {
            assertArrayEquals(cleanup != null && primaryType != Failure.NO_SUPPRESSION ? new Throwable[] {cleanup} : new Throwable[0], primary.getSuppressed());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testLobNullStreams(final boolean blob) throws Exception {
        final LobRow row = new LobRow();
        row.nullStream = true;
        final StringBuilder output = new StringBuilder();
        try (CSVPrinter printer = new CSVPrinter(output, CSVFormat.DEFAULT.builder().setNullString("NULL").get())) {
            printer.printRecords(row.resultSet(blob), false);
            assertEquals(1, printer.getRecordCount());
        }
        assertEquals("NULL" + CSVFormat.DEFAULT.getRecordSeparator(), output.toString());
        assertEquals(0, row.input.closeCount);
        assertEquals(0, row.reader.closeCount);
        assertFalse(row.resultSetClosed.get());
    }

    @ParameterizedTest
    @MethodSource("outputFailures")
    void testLobOutputFailureClosesStream(final boolean blob, final Failure failureType, final boolean sameFailure) throws IOException {
        final LobRow row = new LobRow();
        final Throwable failure = failureType.create();
        final Throwable cleanup = sameFailure ? failure : new AssertionError("close");
        row.input.closeFailure = cleanup;
        row.reader.closeFailure = cleanup;
        final TestWriter output = new TestWriter();
        output.writeFailure = failure;
        try (CSVPrinter printer = new CSVPrinter(output, CSVFormat.DEFAULT.builder().setQuote(null).get())) {
            assertOutcome(failure, () -> printer.printRecords(row.resultSet(blob)));
            assertEquals(0, printer.getRecordCount());
        }
        assertArrayEquals(sameFailure || failureType == Failure.NO_SUPPRESSION ? new Throwable[0] : new Throwable[] {cleanup}, failure.getSuppressed());
        assertEquals(1, row.acquisitions);
        assertEquals(blob ? 1 : 0, row.input.closeCount);
        assertEquals(blob ? 0 : 1, row.reader.closeCount);
        assertFalse(row.resultSetClosed.get());
        assertEquals(1, output.closeCount);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testLobFailureReleasesPrinterLock(final boolean blob) throws Exception {
        final LobRow row = new LobRow();
        final IOException failure = new IOException("read");
        row.input.readFailure = failure;
        row.reader.readFailure = failure;
        row.input.closeFailure = failure;
        row.reader.closeFailure = failure;
        final ExecutorService executor = Executors.newSingleThreadExecutor(task -> {
            final Thread thread = new Thread(task);
            // A broken lock-release implementation must not leave a non-daemon thread blocking the test JVM.
            thread.setDaemon(true);
            return thread;
        });
        try (CSVPrinter printer = new CSVPrinter(new StringBuilder(), CSVFormat.DEFAULT)) {
            assertOutcome(failure, () -> printer.printRecords(row.resultSet(blob)));
            executor.submit(() -> {
                printer.printRecord("after");
                return null;
            }).get(5, TimeUnit.SECONDS);
            assertEquals(1, printer.getRecordCount());
        } finally {
            executor.shutdownNow();
        }
        assertEquals(1, blob ? row.input.closeCount : row.reader.closeCount);
        assertFalse(row.resultSetClosed.get());
    }

    @ParameterizedTest
    @MethodSource("sameFailures")
    void testLobSameFailure(final boolean blob, final Failure failureType) throws IOException {
        final LobRow row = new LobRow();
        final Throwable failure = failureType.create();
        row.input.readFailure = failure;
        row.reader.readFailure = failure;
        row.input.closeFailure = failure;
        row.reader.closeFailure = failure;
        try (CSVPrinter printer = new CSVPrinter(new StringBuilder(), CSVFormat.DEFAULT)) {
            assertOutcome(failure, () -> printer.printRecords(row.resultSet(blob), false));
            assertEquals(0, printer.getRecordCount());
        }
        assertArrayEquals(new Throwable[0], failure.getSuppressed());
        assertEquals(1, blob ? row.input.closeCount : row.reader.closeCount);
        assertFalse(row.resultSetClosed.get());
    }
}
