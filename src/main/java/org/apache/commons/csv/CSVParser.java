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

import static org.apache.commons.csv.Token.Type.COMMENT;
import static org.apache.commons.csv.Token.Type.TOKEN;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import org.apache.commons.io.Charsets;
import org.apache.commons.io.build.AbstractOrigin.FileOrigin;
import org.apache.commons.io.build.AbstractOrigin.PathOrigin;
import org.apache.commons.io.build.AbstractOrigin.URIOrigin;
import org.apache.commons.io.build.AbstractStreamBuilder;
import org.apache.commons.io.function.IOSupplier;

/**
 * Parses CSV files according to the specified format.
 *
 * <p>
 * Use {@link CSVFormat} to select a CSV dialect.
 * </p>
 *
 * <p>
 * The parser reads one record at a time. It cannot go back to a record it has already read.
 * Use a try-with-resources statement to close the parser and its input, even when you read all records.
 * </p>
 *
 * <h2>Creating instances</h2>
 * <p>
 * There are several static factory methods that can be used to create instances for various types of resources:
 * </p>
 * <ul>
 *     <li>{@link #parse(java.io.File, Charset, CSVFormat)}</li>
 *     <li>{@link #parse(String, CSVFormat)}</li>
 *     <li>{@link #parse(java.net.URL, java.nio.charset.Charset, CSVFormat)}</li>
 * </ul>
 * <p>
 * If you already have a {@link Reader}, you can use {@link CSVFormat#parse(Reader)} directly.
 * </p>
 * <pre>
 * try (CSVParser parser = CSVFormat.EXCEL.parse(in)) {
 *     for (CSVRecord record : parser) {
 *         // Process the record.
 *     }
 * }
 * </pre>
 *
 * <h2>Parsing record wise</h2>
 * <p>
 * This example reads a UTF-8 file using the <a href="https://datatracker.ietf.org/doc/html/rfc4180" target="_blank">RFC 4180</a> format.
 * </p>
 *
 * <pre>
 * File csvData = new File("/path/to/csv");
 * try (CSVParser parser = CSVParser.parse(csvData, StandardCharsets.UTF_8, CSVFormat.RFC4180)) {
 *     for (CSVRecord record : parser) {
 *         // Process the record.
 *     }
 * }
 * </pre>
 *
 * <p>
 * To read a file in Excel CSV format, change the format argument.
 * </p>
 *
 * <pre>
 * try (CSVParser parser = CSVParser.parse(csvData, StandardCharsets.UTF_8, CSVFormat.EXCEL)) {
 *     for (CSVRecord record : parser) {
 *         // Process the record.
 *     }
 * }
 * </pre>
 *
 * <p>
 * If the predefined formats don't match the format at hand, custom formats can be defined. More information about
 * customizing CSVFormats is available in {@link CSVFormat CSVFormat Javadoc}.
 * </p>
 *
 * <h2>Parsing into memory</h2>
 * <p>
 * If parsing record-wise is not desired, the contents of the input can be read completely into memory.
 * </p>
 *
 * <pre>{@literal
 * Reader in = new StringReader("a,b\nc,d");
 * try (CSVParser parser = CSVFormat.EXCEL.parse(in)) {
 *     List<CSVRecord> list = parser.getRecords();
 * }
 * }</pre>
 *
 * <p>
 * There are two constraints that have to be kept in mind:
 * </p>
 *
 * <ol>
 *     <li>Parsing into memory starts at the current position of the parser. If you have already parsed records from
 *     the input, those records will not end up in the in-memory representation of your CSV data.</li>
 *     <li>Parsing into memory may consume a lot of system resources depending on the input. For example, if you're
 *     parsing a 150MB file of CSV data the contents will be read completely into memory.</li>
 * </ol>
 *
 * <h2>Notes</h2>
 * <p>
 * The internal parser state is completely covered by the format and the reader state.
 * </p>
 *
 * @see <a href="package-summary.html">package documentation for more details</a>
 */
public final class CSVParser implements Iterable<CSVRecord>, Closeable {

    /**
     * Builds a new {@link CSVParser}.
     *
     * @since 1.13.0
     */
    public static class Builder extends AbstractStreamBuilder<CSVParser, Builder> {

        /**
         * The selected format, or {@code null} to use {@link CSVFormat#DEFAULT}.
         */
        private CSVFormat format;

        /**
         * The starting byte offset, or {@code -1} to use the character offset.
         */
        private long byteOffset = -1;

        /**
         * The starting character offset in the source.
         */
        private long characterOffset;

        /**
         * The number to assign to the first data record.
         */
        private long recordNumber = 1;

        /**
         * Whether to track record positions in bytes.
         */
        private boolean trackBytes;

        /**
         * Constructs a new instance.
         */
        protected Builder() {
            // empty
        }

        /**
         * Constructs a parser and transfers responsibility for closing its reader to the parser.
         *
         * <p>
         * If initialization fails, closing is attempted for a reader acquired from a file, path, or URI origin. Readers from other origins, including
         * caller-supplied readers, streams, and channels, remain open. An initialization failure is preserved, with any distinct closing failure suppressed
         * unless suppression is disabled.
         * </p>
         *
         * @return A new parser.
         * @throws IllegalArgumentException If the header contains missing or duplicate names prohibited by the format.
         * @throws IOException If reading the input or initializing the parser fails.
         */
        @Override
        public CSVParser get() throws IOException {
            return new CSVParser(this);
        }

        /**
         * Tests whether the configured origin opens a reader owned by this builder.
         *
         * @return whether a reader should be closed after failed construction.
         */
        private boolean isReaderOwned() {
            return getOrigin() instanceof FileOrigin || getOrigin() instanceof PathOrigin || getOrigin() instanceof URIOrigin;
        }

        /**
         * Sets the lexer byte offset when the parser does not start parsing at the beginning of the source.
         * <p>
         * By default, the value is {@code -1}, which reuses the character offset for the byte offset.
         * </p>
         *
         * @param byteOffset The lexer byte offset.
         * @return {@code this} instance.
         * @see #setCharacterOffset(long)
         * @since 1.15.0
         */
        public Builder setByteOffset(final long byteOffset) {
            this.byteOffset = byteOffset;
            return asThis();
        }

        /**
         * Sets the lexer character offset when the parser does not start parsing at the beginning of the source.
         *
         * @param characterOffset The lexer character offset.
         * @return {@code this} instance.
         * @see #setByteOffset(long)
         */
        public Builder setCharacterOffset(final long characterOffset) {
            this.characterOffset = characterOffset;
            return asThis();
        }

        /**
         * Sets the CSV format. A copy of the given format is kept.
         *
         * @param format The CSV format, {@code null} resets to {@link CSVFormat#DEFAULT}.
         * @return {@code this} instance.
         */
        public Builder setFormat(final CSVFormat format) {
            this.format = CSVFormat.copy(format);
            return asThis();
        }

        /**
         * Sets the next record number to assign, defaults to {@code 1}.
         *
         * @param recordNumber The next record number to assign.
         * @return {@code this} instance.
         */
        public Builder setRecordNumber(final long recordNumber) {
            this.recordNumber = recordNumber;
            return asThis();
        }

        /**
         * Sets whether to enable byte tracking for the parser.
         *
         * @param trackBytes {@code true} to enable byte tracking; {@code false} to disable it.
         * @return {@code this} instance.
         * @since 1.13.0
         */
        public Builder setTrackBytes(final boolean trackBytes) {
            this.trackBytes = trackBytes;
            return asThis();
        }

    }

    /**
     * Iterates over records from this parser up to the configured row limit.
     */
    final class CSVRecordIterator implements Iterator<CSVRecord> {

        /**
         * The record prefetched by {@link #hasNext()}, or {@code null} if none is pending.
         */
        private CSVRecord current;

        /**
         * The number of records read by this iterator, including any prefetched record.
         */
        private long recordCount;

        /**
         * Creates an iterator at the parser's current position.
         */
        CSVRecordIterator() {
            // empty
        }

        /**
         * Gets the next record if the row limit allows it.
         *
         * @return The next record, or {@code null} at the end of the stream or the row limit.
         * @throws UncheckedIOException If reading or parsing fails.
         */
        private CSVRecord getNextRecord() {
            if (!format.useRow(recordCount + 1)) {
                return null;
            }
            try {
                final CSVRecord record = nextRecord();
                if (record != null) {
                    recordCount++;
                }
                return record;
            } catch (final IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        @Override
        public boolean hasNext() {
            if (isClosed()) {
                return false;
            }
            if (current == null) {
                current = getNextRecord();
            }
            return current != null;
        }

        @Override
        public CSVRecord next() {
            if (isClosed()) {
                throw new NoSuchElementException("CSVParser has been closed");
            }
            CSVRecord next = current;
            current = null;
            if (next == null) {
                // hasNext() wasn't called before
                next = getNextRecord();
                if (next == null) {
                    throw new NoSuchElementException("No more CSV records available");
                }
            }
            return next;
        }

        @Override
        public void remove() {
            throw new UnsupportedOperationException();
        }
    }

    /**
     * Header information based on name and position.
     */
    private static final class Headers {

        /**
         * Header column positions (0-based)
         */
        final Map<String, Integer> headerMap;

        /**
         * Header names in column order
         */
        final List<String> headerNames;

        /**
         * Number of header columns, including duplicate and null names that do not add a distinct entry to {@link #headerMap}.
         */
        final int headerCount;

        /**
         * Stores the header names and their column positions.
         *
         * @param headerMap The mapping from names to column indexes, or {@code null} if headers are disabled.
         * @param headerNames The non-null names in column order.
         * @param headerCount The total number of header columns, including duplicate and null names.
         */
        Headers(final Map<String, Integer> headerMap, final List<String> headerNames, final int headerCount) {
            this.headerMap = headerMap;
            this.headerNames = headerNames;
            this.headerCount = headerCount;
        }
    }

    /**
     * Creates a new builder.
     *
     * @return A new builder.
     * @since 1.13.0
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Creates a parser for the given {@link File}.
     *
     * <p>
     * Call {@link #close()} on the parser to close the underlying stream, even after reading all records.
     * </p>
     *
     * <p>
     * If parser initialization fails, an attempt is made to close the internally opened input. The initialization I/O exception, runtime exception,
     * or error is rethrown unchanged, with any distinct closing failure suppressed unless suppression is disabled.
     * </p>
     *
     * @param file
     *            a CSV file. Must not be null.
     * @param charset
     *            The Charset to decode the given file, {@code null} maps to the {@link Charset#defaultCharset() default Charset}.
     * @param format
     *            the CSVFormat used for CSV parsing, {@code null} maps to {@link CSVFormat#DEFAULT}.
     * @return A new parser
     * @throws IllegalArgumentException If the format settings are inconsistent or the header contains missing or duplicate names prohibited by the format.
     * @throws IOException
     *             If an I/O error occurs
     * @throws CSVException Thrown on invalid CSV input data.
     * @throws NullPointerException if {@code file} is {@code null}.
     */
    public static CSVParser parse(final File file, final Charset charset, final CSVFormat format) throws IOException {
        Objects.requireNonNull(file, "file");
        return parse(file.toPath(), charset, format);
    }

    /**
     * Creates a parser for the given input stream.
     *
     * <p>
     * Call {@link #close()} on the parser to close the input stream, even after reading all records.
     * If parser construction fails, the caller remains responsible for closing the input stream.
     * </p>
     *
     * @param inputStream
     *            an input stream containing CSV-formatted input. Must not be null.
     * @param charset
     *            The charset to decode the input stream, {@code null} maps to the {@link Charset#defaultCharset() default charset}.
     * @param format
     *            the CSVFormat used for CSV parsing, {@code null} maps to {@link CSVFormat#DEFAULT}.
     * @return A new CSVParser configured with the given input stream, charset and format.
     * @throws IllegalArgumentException If the format settings are inconsistent or the header contains missing or duplicate names prohibited by the format.
     * @throws IOException
     *             If there is a problem reading the header or skipping the first record
     * @throws CSVException Thrown on invalid CSV input data.
     * @throws NullPointerException if {@code inputStream} is {@code null}.
     * @since 1.5
     */
    public static CSVParser parse(final InputStream inputStream, final Charset charset, final CSVFormat format)
            throws IOException {
        return parse(new InputStreamReader(inputStream, Charsets.toCharset(charset)), format);
    }

    /**
     * Opens an input stream and attempts to close it if parser construction fails.
     *
     * @param supplier The source of the input stream.
     * @param charset The decoding charset, or {@code null} for the default charset.
     * @param format The CSV format, or {@code null} for {@link CSVFormat#DEFAULT}.
     * @return A parser that owns the input stream.
     * @throws IOException If opening the stream or initializing the parser fails.
     */
    private static CSVParser parse(final IOSupplier<InputStream> supplier, final Charset charset, final CSVFormat format) throws IOException {
        Objects.requireNonNull(supplier, "supplier");
        final InputStream inputStream = supplier.get();
        try {
            return parse(inputStream, charset, format);
        } catch (final IOException | RuntimeException | Error e) {
            // This method allocated the stream and the caller never gets a parser to close, so close it here.
            CloseableUtils.closeSuppressing(inputStream, e);
            throw e;
        }
    }

    /**
     * Creates a parser for the given {@link Path}.
     *
     * <p>
     * Call {@link #close()} on the parser to close the underlying stream, even after reading all records.
     * </p>
     *
     * <p>
     * If parser initialization fails, an attempt is made to close the internally opened input. The initialization I/O exception, runtime exception,
     * or error is rethrown unchanged, with any distinct closing failure suppressed unless suppression is disabled.
     * </p>
     *
     * @param path
     *            a CSV file. Must not be null.
     * @param charset
     *            The Charset to decode the given file, {@code null} maps to the {@link Charset#defaultCharset() default Charset}.
     * @param format
     *            the CSVFormat used for CSV parsing, {@code null} maps to {@link CSVFormat#DEFAULT}.
     * @return A new parser
     * @throws IllegalArgumentException If the format settings are inconsistent or the header contains missing or duplicate names prohibited by the format.
     * @throws IOException
     *             If an I/O error occurs
     * @throws CSVException Thrown on invalid CSV input data.
     * @throws NullPointerException if {@code path} is {@code null}.
     * @since 1.5
     */
    @SuppressWarnings("resource")
    public static CSVParser parse(final Path path, final Charset charset, final CSVFormat format) throws IOException {
        Objects.requireNonNull(path, "path");
        return parse(() -> Files.newInputStream(path), charset, format);
    }

    /**
     * Creates a parser for the given reader.
     *
     * <p>
     * Call {@link #close()} on the parser to close the reader, even after reading all records.
     * If parser construction fails, the caller remains responsible for closing the reader.
     * </p>
     *
     * @param reader
     *            a Reader containing CSV-formatted input. Must not be null.
     * @param format
     *            the CSVFormat used for CSV parsing, {@code null} maps to {@link CSVFormat#DEFAULT}.
     * @return A new CSVParser configured with the given reader and format.
     * @throws IllegalArgumentException If the format settings are inconsistent or the header contains missing or duplicate names prohibited by the format.
     * @throws IOException
     *             If there is a problem reading the header or skipping the first record
     * @throws CSVException Thrown on invalid CSV input data.
     * @throws NullPointerException if {@code reader} is {@code null}.
     * @since 1.5
     */
    public static CSVParser parse(final Reader reader, final CSVFormat format) throws IOException {
        return builder().setReader(reader).setFormat(format).get();
    }

    /**
     * Creates a parser for the given {@link String}.
     *
     * @param string
     *            a CSV string. Must not be null.
     * @param format
     *            the CSVFormat used for CSV parsing, {@code null} maps to {@link CSVFormat#DEFAULT}.
     * @return A new parser
     * @throws IllegalArgumentException If the format settings are inconsistent or the header contains missing or duplicate names prohibited by the format.
     * @throws IOException
     *             If an I/O error occurs
     * @throws CSVException Thrown on invalid CSV input data.
     * @throws NullPointerException if {@code string} is {@code null}.
     */
    public static CSVParser parse(final String string, final CSVFormat format) throws IOException {
        Objects.requireNonNull(string, "string");
        return parse(new StringReader(string), format);
    }

    /**
     * Creates a parser for the given {@link URL}.
     *
     * <p>
     * Call {@link #close()} on the parser to close the underlying stream, even after reading all records.
     * </p>
     *
     * <p>
     * If parser initialization fails, an attempt is made to close the internally opened input. The initialization I/O exception, runtime exception,
     * or error is rethrown unchanged, with any distinct closing failure suppressed unless suppression is disabled.
     * </p>
     *
     * @param url
     *            a URL. Must not be null.
     * @param charset
     *            the charset for the resource, {@code null} maps to the {@link Charset#defaultCharset() default Charset}.
     * @param format
     *            the CSVFormat used for CSV parsing, {@code null} maps to {@link CSVFormat#DEFAULT}.
     * @return A new parser
     * @throws IllegalArgumentException If the format settings are inconsistent or the header contains missing or duplicate names prohibited by the format.
     * @throws IOException
     *             If an I/O error occurs
     * @throws CSVException Thrown on invalid CSV input data.
     * @throws NullPointerException if {@code url} is {@code null}.
     */
    public static CSVParser parse(final URL url, final Charset charset, final CSVFormat format) throws IOException {
        Objects.requireNonNull(url, "url");
        return parse(url::openStream, charset, format);
    }

    /**
     * Comments preceding the header record, or {@code null} if none were read.
     */
    private String headerComment;

    /**
     * Comments after the last record, or {@code null} if none were read.
     */
    private String trailerComment;

    /**
     * The format used to parse the input.
     */
    private final CSVFormat format;

    /**
     * The header names and column positions for this input.
     */
    private final Headers headers;

    /**
     * The lexer that reads fields and records from the input.
     */
    private final Lexer lexer;

    /**
     * The iterator shared by calls to {@link #iterator()}.
     */
    private final CSVRecordIterator csvRecordIterator;

    /** Whether record conversion can proceed without knowing which fields were quoted. */
    private final boolean scanRecords;

    /** Whether the raw fields from a buffer scan need trimming or null conversion. */
    private final boolean needsValueConversion;

    /** Reusable values for records that need token parsing, including any fields already read from the buffer. */
    private final List<String> recordList = new ArrayList<>();

    /**
     * The next record number to assign.
     */
    private long recordNumber;

    /**
     * Lexer offset when the parser does not start parsing at the beginning of the source. Usually used in combination
     * with {@link #recordNumber}.
     */
    private final long byteOffset;

    /**
     * Lexer offset when the parser does not start parsing at the beginning of the source. Usually used in combination
     * with {@link #recordNumber}.
     */
    private final long characterOffset;

    /**
     * The token reused when reading a record one field at a time.
     */
    private final Token reusableToken = new Token();

    /**
     * Constructs a new instance from a builder.
     *
     * @param builder The source builder.
     * @throws IOException Thrown if an I/O error occurs.
     */
    @SuppressWarnings("resource") // Lexer manages ExtendedBufferedReader.
    private CSVParser(final Builder builder) throws IOException {
        // Builder.setFormat already copied the immutable format.
        this.format = builder.format != null ? builder.format : CSVFormat.DEFAULT;
        final boolean readerOwned = builder.isReaderOwned();
        final Reader reader = builder.getReader();
        try {
            this.lexer = new Lexer(format, new ExtendedBufferedReader(reader, builder.getCharset(), builder.trackBytes));
            scanRecords = !format.getTrailingDelimiter() && !isStrictQuoteMode();
            needsValueConversion = format.getTrim() || format.getNullString() != null;
            this.csvRecordIterator = new CSVRecordIterator();
            this.headers = createHeaders();
            this.byteOffset = builder.byteOffset != -1 ? builder.byteOffset : builder.characterOffset;
            this.characterOffset = builder.characterOffset;
            this.recordNumber = builder.recordNumber - 1;
        } catch (final IOException | RuntimeException | Error failure) {
            if (readerOwned) {
                CloseableUtils.closeSuppressing(reader, failure);
            }
            throw failure;
        }
    }

    /**
     * Constructs a new instance using the given {@link CSVFormat}.
     *
     * <p>
     * Call {@link #close()} on the parser to close the reader, even after reading all records.
     * If parser construction fails, the caller remains responsible for closing the reader.
     * </p>
     *
     * @param reader
     *            a Reader containing CSV-formatted input. Must not be null.
     * @param format
     *            the CSVFormat used for CSV parsing. Must not be null.
     * @throws IllegalArgumentException If the format settings are inconsistent or the header contains missing or duplicate names prohibited by the format.
     * @throws NullPointerException If {@code reader} or {@code format} is {@code null}.
     * @throws IOException
     *             If there is a problem reading the header or skipping the first record
     * @throws CSVException Thrown on invalid CSV input data.
     * @deprecated Will be removed in the next major version, use {@link Builder#get()}.
     */
    @Deprecated
    public CSVParser(final Reader reader, final CSVFormat format) throws IOException {
        this(reader, format, 0, 1);
    }

    /**
     * Constructs a new instance using the given {@link CSVFormat}.
     *
     * <p>
     * Call {@link #close()} on the parser to close the reader, even after reading all records.
     * If parser construction fails, the caller remains responsible for closing the reader.
     * </p>
     *
     * @param reader
     *            a Reader containing CSV-formatted input. Must not be null.
     * @param format
     *            the CSVFormat used for CSV parsing. Must not be null.
     * @param characterOffset
     *            Lexer offset when the parser does not start parsing at the beginning of the source.
     * @param recordNumber
     *            The next record number to assign.
     * @throws IllegalArgumentException If the format settings are inconsistent or the header contains missing or duplicate names prohibited by the format.
     * @throws NullPointerException If {@code reader} or {@code format} is {@code null}.
     * @throws IOException
     *             if there is a problem reading the header or skipping the first record
     * @throws CSVException on invalid input.
     * @since 1.1
     * @deprecated Will be removed in the next major version, use {@link Builder#get()}.
     */
    @Deprecated
    public CSVParser(final Reader reader, final CSVFormat format, final long characterOffset, final long recordNumber) throws IOException {
        // @formatter:off
        this(builder()
                .setReader(reader)
                .setFormat(Objects.requireNonNull(format, "format")) // requireNonNull for full compatibility
                .setCharacterOffset(characterOffset)
                .setRecordNumber(recordNumber)
                .setCharset((Charset) null).setTrackBytes(false));
        // @formatter:off
    }

    /**
     * Adds the converted field value, omitting the final unquoted empty field when trailing delimiters are enabled.
     *
     * @param lastRecord Whether this token ends the current record.
     */
    private void addRecordValue(final boolean lastRecord) {
        final String input = format.trim(reusableToken.content.toString());
        // Only drop the empty field produced by an actual trailing delimiter. A quoted empty
        // field ("") is a real value, not a trailing delimiter, so it must be kept.
        if (lastRecord && input.isEmpty() && format.getTrailingDelimiter() && !reusableToken.isQuoted) {
            return;
        }
        recordList.add(handleNull(input, reusableToken.isQuoted, reusableToken.isEscaped));
    }

    /**
     * Closes this parser and its underlying reader.
     *
     * @throws IOException If an I/O error occurs.
     */
    @Override
    public void close() throws IOException {
        lexer.close();
    }

    /**
     * Converts the raw fields from a complete record or the buffered prefix of an incomplete record.
     * The lexer only scans fields that need no unescaping, and the parser excludes formats where quoting affects conversion.
     *
     * @param values The complete record, or {@code null} if the fields are in {@link #recordList}.
     */
    private void convertBufferedValues(final String[] values) {
        if (values != null) {
            for (int i = 0; i < values.length; i++) {
                values[i] = handleNull(format.trim(values[i]), false, false);
            }
        } else {
            for (int i = 0; i < recordList.size(); i++) {
                recordList.set(i, handleNull(format.trim(recordList.get(i)), false, false));
            }
        }
    }

    /**
     * Creates a header map using the format's case sensitivity for header names.
     *
     * @return An empty map from header names to column indexes.
     */
    private Map<String, Integer> createEmptyHeaderMap() {
        return format.getIgnoreHeaderCase() ?
                new TreeMap<>(String.CASE_INSENSITIVE_ORDER) :
                new LinkedHashMap<>();
    }

    /**
     * Creates the name to index mapping if the format defines a header.
     *
     * @return The header information, with a {@code null} header map if the format has no header.
     * @throws IllegalArgumentException If the header contains missing or duplicate names prohibited by the format.
     * @throws IOException If there is a problem reading the header or skipping the first record.
     * @throws CSVException on invalid input.
     */
    private Headers createHeaders() throws IOException {
        Map<String, Integer> headerMap = null;
        List<String> headerNames = null;
        int headerCount = 0;
        final String[] formatHeader = format.getHeader();
        if (formatHeader != null) {
            headerMap = createEmptyHeaderMap();
            String[] headerRecord = null;
            if (formatHeader.length == 0) {
                // read the header from the first line of the file
                final CSVRecord nextRecord = nextRecord();
                if (nextRecord != null) {
                    headerRecord = nextRecord.values();
                    headerComment = nextRecord.getComment();
                }
            } else {
                if (format.getSkipHeaderRecord()) {
                    final CSVRecord nextRecord = nextRecord();
                    if (nextRecord != null) {
                        headerComment = nextRecord.getComment();
                    }
                }
                headerRecord = formatHeader;
            }
            // build the name to index mappings
            if (headerRecord != null) {
                headerCount = headerRecord.length;
                // Track an occurrence of a null, empty or blank header.
                boolean observedMissing = false;
                for (int i = 0; i < headerRecord.length; i++) {
                    final String header = headerRecord[i];
                    final boolean blankHeader = CSVFormat.isBlank(header);
                    if (blankHeader && !format.getAllowMissingColumnNames()) {
                        throw new IllegalArgumentException("A header name is missing in " + Arrays.toString(headerRecord));
                    }
                    final boolean containsHeader = blankHeader ? observedMissing : headerMap.containsKey(header);
                    final DuplicateHeaderMode headerMode = format.getDuplicateHeaderMode();
                    final boolean duplicatesAllowed = headerMode == DuplicateHeaderMode.ALLOW_ALL;
                    final boolean emptyDuplicatesAllowed = headerMode == DuplicateHeaderMode.ALLOW_EMPTY;
                    if (containsHeader && !duplicatesAllowed && !(blankHeader && emptyDuplicatesAllowed)) {
                        throw new IllegalArgumentException(String.format(
                                "The header contains a duplicate name: \"%s\" in %s. If this is valid then use CSVFormat.Builder.setDuplicateHeaderMode().",
                                header, Arrays.toString(headerRecord)));
                    }
                    observedMissing |= blankHeader;
                    if (header != null) {
                        headerMap.put(header, Integer.valueOf(i)); // Explicit boxing is intentional
                        if (headerNames == null) {
                            headerNames = new ArrayList<>(headerRecord.length);
                        }
                        headerNames.add(header);
                    }
                }
            }
        }
        // Make header names Collection immutable
        return new Headers(headerMap, headerNames == null ? Collections.emptyList() : Collections.unmodifiableList(headerNames), headerCount);
    }

    /**
     * Gets the current line number in the input stream.
     *
     * <p>
     * <strong>Note:</strong> If your CSV input has multi-line values, the returned number does not correspond to
     * the record number.
     * </p>
     *
     * @return current line number.
     */
    public long getCurrentLineNumber() {
        return lexer.getCurrentLineNumber();
    }

    /**
     * Gets the first end-of-line string encountered.
     *
     * @return The first end-of-line string.
     * @since 1.5
     */
    public String getFirstEndOfLine() {
        return lexer.getFirstEol();
    }

    /**
     * Gets the header comment, if any.
     * The header comment appears before the header record.
     *
     * @return The header comment for this stream, or null if no comment is available.
     * @since 1.10.0
     */
    public String getHeaderComment() {
        return headerComment;
    }

    /**
     * Gets a copy of the header map as defined in the CSVFormat's header.
     * <p>
     * The map keys are column names. The map values are 0-based indices.
     * </p>
     * <p>
     * <strong>Note:</strong> The map can only provide a one-to-one mapping when the format did not
     * contain null or duplicate column names.
     * </p>
     *
     * @return A copy of the header map.
     */
    public Map<String, Integer> getHeaderMap() {
        if (headers.headerMap == null) {
            return null;
        }
        final Map<String, Integer> map = createEmptyHeaderMap();
        map.putAll(headers.headerMap);
        return map;
    }

    /**
     * Gets the underlying header map.
     *
     * @return The underlying header map.
     */
    Map<String, Integer> getHeaderMapRaw() {
        return headers.headerMap;
    }

    /**
     * Gets the number of header columns, which can exceed the header map size when duplicate or null names are allowed.
     *
     * @return The number of header columns.
     */
    int getHeaderCount() {
        return headers.headerCount;
    }

    /**
     * Gets a read-only list of header names that iterates in column order as defined in the CSVFormat's header.
     * <p>
     * Note: The list provides strings that can be used as keys in the header map.
     * The list will not contain null column names if they were present in the input
     * format.
     * </p>
     *
     * @return read-only list of header names that iterates in column order.
     * @see #getHeaderMap()
     * @since 1.7
     */
    public List<String> getHeaderNames() {
        return Collections.unmodifiableList(headers.headerNames);
    }

    /**
     * Gets the current record number in the input stream.
     *
     * <p>
     * <strong>Note:</strong> If your CSV input has multi-line values, the returned number does not correspond to
     * the line number.
     * </p>
     *
     * @return current record number
     */
    public long getRecordNumber() {
        return recordNumber;
    }

    /**
     * Parses the CSV input according to the given format and returns the content as a list of
     * {@link CSVRecord CSVRecords}.
     *
     * <p>
     * The returned content starts at the current parse-position in the stream.
     * </p>
     * <p>
     * You can use {@link CSVFormat.Builder#setMaxRows(long)} to limit how many rows this method produces.
     * </p>
     *
     * @return list of {@link CSVRecord CSVRecords}, may be empty
     * @throws UncheckedIOException
     *             on parse error or input read-failure
     */
    public List<CSVRecord> getRecords() {
        return stream().collect(Collectors.toList());
    }

    /**
     * Gets the trailer comment, if any.
     * Trailer comments are located between the last record and EOF
     *
     * @return The trailer comment for this stream, or null if no comment is available.
     * @since 1.10.0
     */
    public String getTrailerComment() {
        return trailerComment;
    }

    /**
     * Converts a null marker according to the format's quoting and escaping rules.
     *
     * @param input The field value after any trimming.
     * @param isQuoted Whether the field was quoted.
     * @param isEscaped Whether the lexer translated an escape sequence.
     * @return {@code null} for a null marker, or the input otherwise.
     */
    private String handleNull(final String input, final boolean isQuoted, final boolean isEscaped) {
        final String nullString = format.getNullString();
        final boolean strictQuoteMode = isStrictQuoteMode();
        if (input.equals(nullString)) {
            // A token that needed an escape translation cannot be the null marker: printing null emits the null
            // string without escaping it (it may be quoted, but never escaped), so an escaped "\N" for nullString
            // "\N" can only have come from a field whose value really is "\N".
            // nullString = NULL(String), distinguish between "NULL" and NULL in ALL_NON_NULL or NON_NUMERIC quote mode
            return isEscaped || strictQuoteMode && isQuoted ? input : null;
        }
        // don't set nullString, distinguish between "" and ,, (absent values) in All_NON_NULL or NON_NUMERIC quote mode
        return strictQuoteMode && nullString == null && input.isEmpty() && !isQuoted ? null : input;
    }

    /**
     * Checks whether there is a header comment.
     * The header comment appears before the header record.
     * Note that if the parser's format has been given an explicit header
     * (with {@link CSVFormat.Builder#setHeader(String...)} or another overload)
     * and the header record is not being skipped
     * ({@link CSVFormat#getSkipHeaderRecord()} returns {@code false}) then any initial comments
     * will be associated with the first record, not the header.
     *
     * @return true if this parser has seen a header comment, false otherwise
     * @since 1.10.0
     */
    public boolean hasHeaderComment() {
        return headerComment != null;
    }

    /**
     * Checks whether there is a trailer comment.
     * Trailer comments are located between the last record and EOF.
     * The trailer comments will only be available after the parser has
     * finished processing this stream.
     *
     * @return true if this parser has seen a trailer comment, false otherwise
     * @since 1.10.0
     */
    public boolean hasTrailerComment() {
        return trailerComment != null;
    }

    /**
     * Tests whether this parser is closed.
     *
     * @return whether this parser is closed.
     */
    public boolean isClosed() {
        return lexer.isClosed();
    }

    /**
     * Tests whether the format's {@link QuoteMode} is {@link QuoteMode#ALL_NON_NULL} or {@link QuoteMode#NON_NUMERIC}.
     *
     * @return true if the format's {@link QuoteMode} is {@link QuoteMode#ALL_NON_NULL} or
     *         {@link QuoteMode#NON_NUMERIC}.
     */
    private boolean isStrictQuoteMode() {
        return format.getQuoteMode() == QuoteMode.ALL_NON_NULL ||
               format.getQuoteMode() == QuoteMode.NON_NUMERIC;
    }

    /**
     * Returns the record iterator.
     *
     * <p>
     * An {@link IOException} caught during iteration is rethrown as an {@link UncheckedIOException}.
     * </p>
     * <p>
     * If the parser is closed, the iterator will not yield any more records.
     * A call to {@link Iterator#hasNext()} will return {@code false} and
     * a call to {@link Iterator#next()} will throw a
     * {@link NoSuchElementException}.
     * </p>
     * <p>
     * If it is necessary to construct an iterator which is usable after the
     * parser is closed, one option is to extract all records as a list with
     * {@link #getRecords()}, and return an iterator to that list.
     * </p>
     * <p>
     * You can use {@link CSVFormat.Builder#setMaxRows(long)} to limit how many rows an Iterator produces.
     * </p>
     */
    @Override
    public Iterator<CSVRecord> iterator() {
        return csvRecordIterator;
    }

    /**
     * Parses the next record from the current point in the stream.
     *
     * @return The next record, or {@code null} at the end of the stream.
     * @throws IOException If reading fails.
     * @throws CSVException If the input is invalid.
     */
    CSVRecord nextRecord() throws IOException {
        recordList.clear();
        final long startCharPosition = lexer.getCharacterPosition() + characterOffset;
        final long startBytePosition = lexer.getBytesRead() + byteOffset;
        if (scanRecords) {
            final String[] values = lexer.readBufferedRecord(recordList);
            if (needsValueConversion) {
                convertBufferedValues(values);
            }
            if (values != null) {
                return new CSVRecord(this, values, null, ++recordNumber, startCharPosition, startBytePosition);
            }
        }
        return nextRecordFromTokens(startCharPosition, startBytePosition);
    }

    /**
     * Parses a record one token at a time, keeping any fields already collected by the buffered record scan.
     *
     * @param startCharPosition Character position before the record scan.
     * @param startBytePosition Byte position before the record scan.
     * @return The next record, or {@code null} at the end of the stream.
     * @throws IOException If reading or parsing fails.
     */
    private CSVRecord nextRecordFromTokens(final long startCharPosition, final long startBytePosition) throws IOException {
        StringBuilder commentBuffer = null;
        do {
            reusableToken.reset();
            lexer.nextToken(reusableToken);
            switch (reusableToken.type) {
            case TOKEN:
                addRecordValue(false);
                break;
            case EORECORD:
                addRecordValue(true);
                break;
            case EOF:
                if (reusableToken.isReady) {
                    addRecordValue(true);
                } else if (commentBuffer != null) {
                    trailerComment = commentBuffer.toString();
                }
                break;
            case INVALID:
                throw new CSVException("(line %,d) invalid parse sequence", getCurrentLineNumber());
            case COMMENT:
                if (commentBuffer == null) {
                    commentBuffer = new StringBuilder();
                } else {
                    commentBuffer.append(Constants.LF);
                }
                commentBuffer.append(reusableToken.content);
                break;
            default:
                throw new CSVException("Unexpected Token type: %s", reusableToken.type);
            }
        } while (reusableToken.type == TOKEN || reusableToken.type == COMMENT);
        if (recordList.isEmpty()) {
            return null;
        }
        return new CSVRecord(this, recordList.toArray(Constants.EMPTY_STRING_ARRAY), Objects.toString(commentBuffer, null), ++recordNumber,
                startCharPosition, startBytePosition);
    }

    /**
     * Returns a sequential {@code Stream} with this collection as its source.
     * <p>
     * If the parser is closed, the stream will not produce any more values.
     * See the comments in {@link #iterator()}.
     * </p>
     * <p>
     * You can use {@link CSVFormat.Builder#setMaxRows(long)} to limit how many rows a Stream produces.
     * </p>
     *
     * @return A sequential {@code Stream} with this collection as its source.
     * @since 1.9.0
     */
    public Stream<CSVRecord> stream() {
        return StreamSupport.stream(Spliterators.spliteratorUnknownSize(iterator(), Spliterator.ORDERED), false);
    }

}
