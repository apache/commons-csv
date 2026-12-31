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

import static org.apache.commons.csv.Constants.CR;
import static org.apache.commons.csv.Constants.LF;
import static org.apache.commons.csv.Constants.SP;

import java.io.Closeable;
import java.io.Flushable;
import java.io.IOException;
import java.sql.Blob;
import java.sql.Clob;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Stream;

import org.apache.commons.io.function.Erase;
import org.apache.commons.io.function.IOConsumer;
import org.apache.commons.io.function.IOStream;

/**
 * Prints values in a {@link CSVFormat CSV format}.
 *
 * <p>Values can be appended to the output by calling the {@link #print(Object)} method.
 * Values are printed according to {@link String#valueOf(Object)}.
 * To complete a record the {@link #println()} method has to be called.
 * Comments can be appended by calling {@link #printComment(String)}.
 * However a comment will only be written to the output if the {@link CSVFormat} supports comments.
 * </p>
 *
 * <p>The printer also supports appending a complete record at once by calling {@link #printRecord(Object...)}
 * or {@link #printRecord(Iterable)}.
 * Furthermore {@link #printRecords(Object...)}, {@link #printRecords(Iterable)} and {@link #printRecords(ResultSet)}
 * methods can be used to print several records at once.
 * </p>
 *
 * <p>
 * With a quote character set and {@link QuoteMode#MINIMAL} in effect, printing a complete record leaves an empty first field unquoted when another field
 * follows. A single empty field is quoted to preserve the record when empty lines are ignored. Calling {@link #print(Object)} writes the field immediately
 * and therefore quotes an empty first field even if more fields are added later. See {@link CSVFormat#printRecord(Appendable, Object...)} for details,
 * including the handling of streamed values.
 * </p>
 *
 * <p>Example:</p>
 *
 * <pre>
 * try (CSVPrinter printer = new CSVPrinter(new FileWriter("csv.txt"), CSVFormat.EXCEL)) {
 *     printer.printRecord("id", "userName", "firstName", "lastName", "birthday");
 *     printer.printRecord(1, "john73", "John", "Doe", LocalDate.of(1973, 9, 15));
 *     printer.println();
 *     printer.printRecord(2, "mary", "Mary", "Meyer", LocalDate.of(1985, 3, 29));
 * } catch (IOException ex) {
 *     ex.printStackTrace();
 * }
 * </pre>
 *
 * <p>This code will write the following to csv.txt:</p>
 * <pre>
 *id,userName,firstName,lastName,birthday
 *1,john73,John,Doe,1973-09-15
 *
 *2,mary,Mary,Meyer,1985-03-29
 *</pre>
 */
public final class CSVPrinter implements Flushable, Closeable {

    /**
     * Prints the fields supplied by an iterable, stream, or JDBC callback while the caller holds the printer lock.
     *
     * <p>
     * Only an empty first field can be deferred. Keep it local to this operation so a failure before the first write cannot affect the next record.
     * Ordered stream callbacks may run on another thread and must not reacquire the lock.
     * </p>
     */
    private final class RecordPrinter implements IOConsumer<Object> {

        /**
         * Whether the first field needs quotes if the record ends here.
         */
        private volatile boolean emptyFirst;

        /**
         * Whether parallel workers must discard any remaining fields.
         */
        private boolean stopped;

        /**
         * Creates a field consumer for a single record.
         */
        private RecordPrinter() {
            // empty
        }

        @Override
        public void accept(final Object value) throws IOException {
            if (newRecord) {
                emptyFirst = printRecordValue(value, emptyFirst);
            } else {
                format.printRecordValue(value, appendable, false);
            }
        }

        /**
         * Serializes a parallel worker's write with {@link #stop()} without reacquiring the printer lock.
         *
         * @param value The field to print.
         * @throws IOException If an I/O error occurs.
         */
        private synchronized void acceptParallel(final Object value) throws IOException {
            if (!stopped) {
                accept(value);
            }
        }

        /**
         * Writes any pending quotes and terminates the record.
         *
         * @throws IOException If an I/O error occurs.
         */
        private void finish() throws IOException {
            endOfRecord(emptyFirst);
        }

        /**
         * Waits for a write in progress and prevents later writes. A parallel stream can report a failure while other workers are still running.
         */
        private synchronized void stop() {
            stopped = true;
        }
    }

    /** The place that the values get written. */
    private final Appendable appendable;

    /**
     * The format used to write fields and records.
     */
    private final CSVFormat format;

    /**
     * Whether the next field starts a record. A parallel stream can write the first field on a worker thread.
     */
    private volatile boolean newRecord = true;

    /**
     * The number of records printed, including any header record printed by the constructor.
     */
    private long recordCount;

    /**
     * Serializes writes to the output and updates to the printer state.
     */
    private final ReentrantLock lock = new ReentrantLock();

    /**
     * Creates a printer that will print values to the given stream following the CSVFormat.
     * <p>
     * Currently, only a pure encapsulation format or a pure escaping format is supported. Hybrid formats (encapsulation and escaping with a different
     * character) are not supported.
     * </p>
     *
     * <p>
     * If construction fails, the caller retains responsibility for closing the supplied output.
     * </p>
     *
     * @param appendable stream to which to print. Must not be null.
     * @param format     The CSV format. Must not be null.
     * @throws IOException              thrown if the optional header cannot be printed.
     * @throws IllegalArgumentException thrown if the parameters of the format are inconsistent.
     * @throws NullPointerException     thrown if either parameters are null.
     */
    public CSVPrinter(final Appendable appendable, final CSVFormat format) throws IOException {
        Objects.requireNonNull(appendable, "appendable");
        Objects.requireNonNull(format, "format");
        this.appendable = appendable;
        this.format = format.copy();
        // TODO: Is it a good idea to do this here instead of on the first call to a print method?
        // It seems a pain to have to track whether the header has already been printed or not.
        final String[] headerComments = format.getHeaderComments();
        if (headerComments != null) {
            for (final String line : headerComments) {
                printComment(line);
            }
        }
        if (format.getHeader() != null && !format.getSkipHeaderRecord()) {
            this.printRecord((Object[]) format.getHeader());
        }
    }

    /**
     * Closes the underlying output, flushing it first if {@link CSVFormat#getAutoFlush()} is {@code true}.
     *
     * <p>
     * Delegates to {@link #close(boolean) close(false)}, including its failure handling.
     * </p>
     *
     * @throws IOException if an I/O error occurs.
     */
    @Override
    public void close() throws IOException {
        close(false);
    }

    /**
     * Closes the underlying output with an optional flush first.
     *
     * <p>
     * The output is flushed if {@code flush} or {@link CSVFormat#getAutoFlush()} is {@code true}, provided it implements {@link Flushable}.
     * If the output implements {@link Closeable}, closing is attempted even if flushing throws an {@link IOException}, {@link RuntimeException},
     * or {@link Error}.
     * </p>
     *
     * <p>
     * A flush failure is rethrown unchanged. A distinct closing failure is added as a suppressed exception unless suppression is disabled.
     * If flushing succeeds or is not requested, a closing failure is propagated unchanged.
     * </p>
     *
     * <p>
     * Closing after a flush failure does not guarantee that all output has been written; the output may be incomplete.
     * </p>
     *
     * @param flush whether to flush before closing, in addition to the format's auto-flush setting.
     * @throws IOException if an I/O error occurs.
     * @since 1.6
     * @see CSVFormat#getAutoFlush()
     */
    public void close(final boolean flush) throws IOException {
        final Closeable closeable = appendable instanceof Closeable ? (Closeable) appendable : null;
        CloseableUtils.use(closeable, ignored -> {
            if (flush || format.getAutoFlush()) {
                flush();
            }
        });
    }

    /**
     * Ends the current record while the caller holds the printer lock.
     *
     * @param emptyFirst Whether the entire record is a deferred empty field.
     * @throws IOException If an I/O error occurs.
     */
    private void endOfRecord(final boolean emptyFirst) throws IOException {
        if (emptyFirst) {
            format.printQuotedEmpty(appendable);
            newRecord = false;
        }
        format.println(appendable);
        newRecord = true;
    }

    /**
     * Flushes the underlying stream.
     *
     * @throws IOException
     *             If an I/O error occurs
     */
    @Override
    public void flush() throws IOException {
        if (appendable instanceof Flushable) {
            ((Flushable) appendable).flush();
        }
    }

    /**
     * Gets the target Appendable.
     *
     * @return The target Appendable.
     */
    public Appendable getOut() {
        return appendable;
    }

    /**
     * Gets the record count printed. This includes the header record written by the constructor when the format has a header and
     * {@link CSVFormat#getSkipHeaderRecord()} is false; it does not include comments or headers written by {@link #printHeaders(ResultSet)}.
     *
     * @return The record count, including the header record written by the constructor.
     * @since 1.13.0
     */
    public long getRecordCount() {
        return recordCount;
    }

    /**
     * Prints the next value on the line immediately.
     *
     * <p>
     * The value is escaped or encapsulated as needed. In minimal quote mode, an empty first field is quoted when quoting is enabled because it may be
     * the only field. Use {@link #printRecord(Object...)} to supply the entire record.
     * </p>
     *
     * @param value
     *            value to be output.
     * @throws IOException
     *             If an I/O error occurs
     */
    public void print(final Object value) throws IOException {
        lock.lock();
        try {
            format.print(value, appendable, newRecord);
            newRecord = false;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Prints a comment on a new line among the delimiter-separated values.
     *
     * <p>
     * Comments will always begin on a new line and occupy at least one full line. The character specified to start
     * comments and a space will be inserted at the beginning of each new line in the comment.
     * </p>
     *
     * <p>
     * If comments are disabled in the current CSV format this method does nothing.
     * </p>
     *
     * <p>This method detects line breaks inside the comment string and inserts {@link CSVFormat#getRecordSeparator()}
     * to start a new line of the comment. Note that this might produce unexpected results for formats that do not use
     * line breaks as record separators.</p>
     *
     * @param comment
     *            the comment to output
     * @throws IOException
     *             If an I/O error occurs
     */
    public void printComment(final String comment) throws IOException {
        lock.lock();
        try {
            if (comment == null || !format.isCommentMarkerSet()) {
                return;
            }
            if (!newRecord) {
                endOfRecord(false);
            }
            appendable.append(format.getCommentMarker().charValue()); // Explicit unboxing is intentional
            appendable.append(SP);
            for (int i = 0; i < comment.length(); i++) {
                final char c = comment.charAt(i);
                switch (c) {
                case CR:
                    if (i + 1 < comment.length() && comment.charAt(i + 1) == LF) {
                        i++;
                    }
                    // falls-through: break intentionally excluded.
                case LF:
                    printCommentSeparator();
                    appendable.append(format.getCommentMarker().charValue()); // Explicit unboxing is intentional
                    appendable.append(SP);
                    break;
                default:
                    appendable.append(c);
                    break;
                }
            }
            printCommentSeparator();
        } finally {
            lock.unlock();
        }
    }

    /**
     * Ends a comment line with the record separator only. A comment is not a record, so the trailing delimiter that
     * {@link #println()} writes must not follow it.
     *
     * @throws IOException If an I/O error occurs.
     */
    private void printCommentSeparator() throws IOException {
        final String recordSeparator = format.getRecordSeparator();
        if (recordSeparator != null) {
            appendable.append(recordSeparator);
        }
        newRecord = true;
    }

    /**
     * Prints headers for a result set based on its metadata.
     *
     * @param resultSet The ResultSet to query for metadata.
     * @throws IOException If an I/O error occurs.
     * @throws SQLException If a database access error occurs or this method is called on a closed result set.
     * @since 1.9.0
     */
    public void printHeaders(final ResultSet resultSet) throws IOException, SQLException {
        lock.lock();
        try {
            try (IOStream<String> stream = IOStream.of(format.builder().setHeader(resultSet).get().getHeader())) {
                printRecordValues(stream);
            }
        } finally {
            lock.unlock();
        }
    }

    /**
     * Prints the record separator.
     *
     * @throws IOException
     *             If an I/O error occurs
     */
    public void println() throws IOException {
        lock.lock();
        try {
            endOfRecord(false);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Prints the given values as a single record of delimiter-separated values followed by the record separator.
     *
     * <p>
     * Values are quoted and escaped as described by {@link CSVFormat#printRecord(Appendable, Object...)}. This method ends the record, so there is no need
     * to call {@link #println()}.
     * </p>
     *
     * @param values The values to output, or {@code null} for an empty iterable.
     * @throws IOException If an I/O error occurs.
     */
    public void printRecord(final Iterable<?> values) throws IOException {
        lock.lock();
        try {
            final RecordPrinter record = new RecordPrinter();
            if (values != null) {
                // Preserve bulk traversal. Polling an iterator can drain a flatMap and close its readers before the first field is printed.
                values.spliterator().forEachRemaining(value -> {
                    try {
                        record.accept(value);
                    } catch (final IOException e) {
                        throw Erase.rethrow(e); // Propagate the original IOException through the Consumer.
                    }
                });
            }
            record.finish();
            recordCount++;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Prints the given values as a single record of delimiter-separated values followed by the record separator.
     *
     * <p>
     * Values are quoted and escaped as described by {@link CSVFormat#printRecord(Appendable, Object...)}. This method ends the record, so there is no need
     * to call {@link #println()}.
     * </p>
     *
     * @param values The values to output.
     * @throws IOException If an I/O error occurs.
     */
    public void printRecord(final Object... values) throws IOException {
        Objects.requireNonNull(values, "values");
        lock.lock();
        try {
            boolean emptyFirst = false;
            for (final Object value : values) {
                emptyFirst = printRecordValue(value, emptyFirst);
            }
            endOfRecord(emptyFirst);
            recordCount++;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Prints the given values as a single record of delimiter-separated values followed by the record separator.
     *
     * <p>
     * Values are quoted and escaped as described by {@link CSVFormat#printRecord(Appendable, Object...)}. This method ends the record, so there is no need
     * to call {@link #println()}. The caller remains responsible for closing the stream.
     * </p>
     *
     * <p>
     * If a parallel stream fails, this method waits for any field write in progress and prevents further writes from that stream before propagating the
     * failure. The output may contain a partial record, which is not counted.
     * </p>
     *
     * @param stream The values to output.
     * @throws IOException If an I/O error occurs.
     * @throws NullPointerException If the stream is {@code null}.
     * @since 1.10.0
     */
    @SuppressWarnings("resource") // caller closes.
    public void printRecord(final Stream<?> stream) throws IOException {
        lock.lock();
        try {
            printRecordValues(IOStream.adapt(Objects.requireNonNull(stream, "stream")));
            recordCount++;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Prints one record, treating the elements of an object array or iterable as separate fields.
     *
     * @param value The array, iterable, or single value to print.
     * @throws IOException If writing the record fails.
     */
    private void printRecordObject(final Object value) throws IOException {
        if (value instanceof Object[]) {
            this.printRecord((Object[]) value);
        } else if (value instanceof Iterable) {
            this.printRecord((Iterable<?>) value);
        } else {
            this.printRecord(value);
        }
    }

    /**
     * Prints records in encounter order up to the configured row limit.
     *
     * @param stream The source of records.
     * @throws IOException If reading or writing a record fails.
     */
    @SuppressWarnings("resource")
    private void printRecords(final IOStream<?> stream) throws IOException {
        format.limit(stream).forEachOrdered(this::printRecordObject);
    }

    /**
     * Prints the elements of the given {@link Iterable} as records.
     *
     * <p>
     * An element that is an {@link Iterable} is printed using {@link #printRecord(Iterable)}; an {@code Object[]} is printed using
     * {@link #printRecord(Object...)}. Any other element is printed as a record of one value. Primitive arrays and streams are treated as single values.
     * If all elements are single values, this method prints one record per element, whereas {@link #printRecord(Iterable)} prints them as a single record.
     * </p>
     *
     * <p>
     * {@link CSVFormat.Builder#setMaxRows(long)} limits the number of records printed by this call. Values less than or equal to zero mean no limit.
     * </p>
     *
     * <p>
     * Given the following data structure:
     * </p>
     *
     * <pre>{@literal
     * List<String[]> data = new ArrayList<>();
     * data.add(new String[]{ "A", "B", "C" });
     * data.add(new String[]{ "1", "2", "3" });
     * data.add(new String[]{ "A1", "B2", "C3" });
     * }</pre>
     *
     * <p>
     * Calling this method with {@link CSVFormat#DEFAULT} prints the following records, each terminated by {@code "\r\n"}:
     * </p>
     *
     * <pre>
     *A,B,C
     *1,2,3
     *A1,B2,C3
     *</pre>
     *
     * @param values
     *            the values to print.
     * @throws IOException
     *             If an I/O error occurs
     */
    @SuppressWarnings("resource")
    public void printRecords(final Iterable<?> values) throws IOException {
        printRecords(IOStream.of(values));
    }

    /**
     * Prints the elements of the given array as records.
     *
     * <p>
     * An element that is an {@link Iterable} is printed using {@link #printRecord(Iterable)}; an {@code Object[]} is printed using
     * {@link #printRecord(Object...)}. Any other element is printed as a record of one value. Primitive arrays and streams are treated as single values.
     * If all elements are single values, this method prints one record per element, whereas {@link #printRecord(Object...)} prints them as a single record.
     * </p>
     *
     * <p>
     * {@link CSVFormat.Builder#setMaxRows(long)} limits the number of records printed by this call. Values less than or equal to zero mean no limit.
     * </p>
     *
     * <p>
     * Given the following data structure:
     * </p>
     *
     * <pre>
     * String[][] data = new String[3][];
     * data[0] = new String[]{ "A", "B", "C" };
     * data[1] = new String[]{ "1", "2", "3" };
     * data[2] = new String[]{ "A1", "B2", "C3" };
     * </pre>
     *
     * <p>
     * Calling this method with {@link CSVFormat#DEFAULT} prints the following records, each terminated by {@code "\r\n"}:
     * </p>
     *
     * <pre>
     *A,B,C
     *1,2,3
     *A1,B2,C3
     *</pre>
     *
     * @param values
     *            the values to print.
     * @throws IOException
     *             If an I/O error occurs
     */
    public void printRecords(final Object... values) throws IOException {
        printRecords(Arrays.asList(values));
    }

    /**
     * Prints all the objects in the given JDBC result set.
     * <p>
     * You can use {@link CSVFormat.Builder#setMaxRows(long)} to limit how many rows a result set produces. This is most useful when you cannot limit rows
     * through {@link Statement#setLargeMaxRows(long)} or {@link Statement#setMaxRows(int)}.
     * </p>
     *
     * <p>
     * Closing is attempted for readers and streams obtained from {@link Clob} and {@link Blob} values after printing, including when printing fails.
     * A printing failure is preserved, with any distinct closing failure suppressed unless suppression is disabled. A closing failure after successful
     * printing is propagated unchanged. The caller retains responsibility for closing the result set. Output may be incomplete after a failure.
     * </p>
     *
     * @param resultSet The values to print.
     * @throws IOException  If an I/O error occurs.
     * @throws SQLException Thrown when a database access error occurs.
     */
    public void printRecords(final ResultSet resultSet) throws SQLException, IOException {
        final int columnCount = resultSet.getMetaData().getColumnCount();
        // Count the rows produced here instead of ResultSet.getRow(): getRow() is the absolute cursor
        // position, which is optional for TYPE_FORWARD_ONLY result sets and returns 0 there, silently
        // disabling maxRows. Mirrors the row-produced counter the parser uses (CSV-327).
        long rowCount = 0;
        while (format.useRow(rowCount + 1) && resultSet.next()) {
            lock.lock();
            try {
                final RecordPrinter record = new RecordPrinter();
                for (int i = 1; i <= columnCount; i++) {
                    final Object object = resultSet.getObject(i);
                    if (object instanceof Clob) {
                        CloseableUtils.use(((Clob) object).getCharacterStream(), record);
                    } else if (object instanceof Blob) {
                        CloseableUtils.use(((Blob) object).getBinaryStream(), record);
                    } else {
                        record.accept(object);
                    }
                }
                record.finish();
                recordCount++;
            } finally {
                lock.unlock();
            }
            rowCount++;
        }
    }

    /**
     * Prints all the objects with metadata in the given JDBC result set based on the header boolean.
     * <p>
     * You can use {@link CSVFormat.Builder#setMaxRows(long)} to limit how many rows a result set produces. This is most useful when you cannot limit rows
     * through {@link Statement#setLargeMaxRows(long)} or {@link Statement#setMaxRows(int)}.
     * </p>
     *
     * <p>
     * Stream ownership and cleanup failure handling are as described by {@link #printRecords(ResultSet)}.
     * </p>
     *
     * @param resultSet source of row data.
     * @param printHeader whether to print headers.
     * @throws IOException If an I/O error occurs
     * @throws SQLException Thrown if a database access error occurs
     * @since 1.9.0
     */
    public void printRecords(final ResultSet resultSet, final boolean printHeader) throws SQLException, IOException {
        if (printHeader) {
            printHeaders(resultSet);
        }
        printRecords(resultSet);
    }

    /**
     * Prints the elements of the given {@link Stream} as records.
     *
     * <p>
     * An element that is an {@link Iterable} is printed using {@link #printRecord(Iterable)}; an {@code Object[]} is printed using
     * {@link #printRecord(Object...)}. Any other element is printed as a record of one value. Primitive arrays and streams are treated as single values.
     * If all elements are single values, this method prints one record per element, whereas {@link #printRecord(Stream)} prints them as a single record.
     * </p>
     *
     * <p>
     * {@link CSVFormat.Builder#setMaxRows(long)} limits the number of records printed by this call. Values less than or equal to zero mean no limit.
     * </p>
     *
     * <p>
     * Given the following data structure:
     * </p>
     *
     * <pre>{@literal
     * List<String[]> data = new ArrayList<>();
     * data.add(new String[]{ "A", "B", "C" });
     * data.add(new String[]{ "1", "2", "3" });
     * data.add(new String[]{ "A1", "B2", "C3" });
     * Stream<String[]> stream = data.stream();
     * }</pre>
     *
     * <p>
     * Calling this method with {@link CSVFormat#DEFAULT} prints the following records, each terminated by {@code "\r\n"}:
     * </p>
     *
     * <pre>
     *A,B,C
     *1,2,3
     *A1,B2,C3
     *</pre>
     *
     * @param values
     *            the values to print.
     * @throws IOException
     *             If an I/O error occurs
     * @since 1.10.0
     */
    @SuppressWarnings({ "resource" }) // Caller closes.
    public void printRecords(final Stream<?> values) throws IOException {
        printRecords(IOStream.adapt(values));
    }

    /**
     * Prints a field while the caller holds the printer lock.
     *
     * <p>
     * Leave the printer at the start of the record until the first field or its following delimiter has been written. If the first write fails, a retry
     * must not inherit a pending empty field.
     * </p>
     *
     * @param value The field to print.
     * @param emptyFirst Whether the previous field was a deferred empty first field.
     * @return Whether this field is a deferred empty first field.
     * @throws IOException If an I/O error occurs.
     */
    private boolean printRecordValue(final Object value, final boolean emptyFirst) throws IOException {
        final boolean first = newRecord;
        final boolean deferred = format.printRecordValue(value, appendable, first && !emptyFirst);
        if (first && !deferred) {
            newRecord = false;
        }
        return deferred;
    }

    /**
     * Writes one record in encounter order, leaving the caller to count it if appropriate.
     *
     * @param values The fields to print.
     * @throws IOException If an I/O error occurs.
     */
    private void printRecordValues(final IOStream<?> values) throws IOException {
        final RecordPrinter record = new RecordPrinter();
        if (values.isParallel()) {
            try {
                values.forEachOrdered(record::acceptParallel);
            } finally {
                record.stop();
            }
        } else {
            values.forEachOrdered(record);
        }
        record.finish();
    }
}
