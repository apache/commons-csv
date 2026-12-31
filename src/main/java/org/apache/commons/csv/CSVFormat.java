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

import static org.apache.commons.io.IOUtils.EOF;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InvalidObjectException;
import java.io.NotActiveException;
import java.io.ObjectInputStream;
import java.io.Reader;
import java.io.Serializable;
import java.io.Writer;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

import org.apache.commons.io.IOUtils;
import org.apache.commons.io.function.IOStream;
import org.apache.commons.io.function.Uncheck;
import org.apache.commons.io.output.AppendableOutputStream;
import org.apache.commons.io.output.StringBuilderWriter;

/**
 * Specifies the format of a CSV file for parsing and writing.
 *
 * <h2>Using predefined formats</h2>
 *
 * <p>
 * You can use one of the predefined formats:
 * </p>
 *
 * <ul>
 * <li>{@link #DEFAULT}</li>
 * <li>{@link #EXCEL}</li>
 * <li>{@link #INFORMIX_UNLOAD}</li>
 * <li>{@link #INFORMIX_UNLOAD_CSV}</li>
 * <li>{@link #MONGODB_CSV}</li>
 * <li>{@link #MONGODB_TSV}</li>
 * <li>{@link #MYSQL}</li>
 * <li>{@link #ORACLE}</li>
 * <li>{@link #POSTGRESQL_CSV}</li>
 * <li>{@link #POSTGRESQL_TEXT}</li>
 * <li>{@link #RFC4180}</li>
 * <li>{@link #TDF}</li>
 * </ul>
 *
 * <p>
 * For example:
 * </p>
 *
 * <pre>
 * try (CSVParser parser = CSVFormat.EXCEL.parse(reader)) {
 *     // Process the records.
 * }
 * </pre>
 *
 * <p>
 * The {@link CSVParser} provides static methods to parse other input types, for example:
 * </p>
 *
 * <pre>
 * try (CSVParser parser = CSVParser.parse(file, StandardCharsets.US_ASCII, CSVFormat.EXCEL)) {
 *     // Process the records.
 * }
 * </pre>
 *
 * <h2>Defining formats</h2>
 *
 * <p>
 * You can extend a format by calling the {@code set} methods. For example:
 * </p>
 *
 * <pre>
 * CSVFormat.EXCEL.builder().setNullString("N/A").setIgnoreSurroundingSpaces(true).get();
 * </pre>
 *
 * <h2>Defining column names</h2>
 *
 * <p>
 * To define the column names you want to use to access records, write:
 * </p>
 *
 * <pre>
 * CSVFormat.EXCEL.builder().setHeader("Col1", "Col2", "Col3").get();
 * </pre>
 *
 * <p>
 * Calling {@link Builder#setHeader(String...)} lets you use the given names to address values in a {@link CSVRecord}, and assumes that your CSV source does not
 * contain a first record that also defines column names.
 * </p>
 *
 * <p>
 * If it does, then you are overriding this metadata with your names and you should skip the first record by calling
 * {@link Builder#setSkipHeaderRecord(boolean)} with {@code true}.
 * </p>
 *
 * <h2>Parsing</h2>
 *
 * <p>
 * You can use a format directly to parse a reader. For example, to parse an Excel CSV file whose first record contains column names, write:
 * </p>
 *
 * <pre>
 * CSVFormat format = CSVFormat.EXCEL.builder().setHeader().get();
 * try (CSVParser parser = format.parse(reader)) {
 *     // Process the records.
 * }
 * </pre>
 *
 * <p>
 * For other input types, like resources, files, and URLs, use the static methods on {@link CSVParser}.
 * </p>
 *
 * <h2>Referencing columns safely</h2>
 *
 * <p>
 * If your source contains a header record, you can simplify your code and safely reference columns, by using {@link Builder#setHeader(String...)} with no
 * arguments:
 * </p>
 *
 * <pre>
 * CSVFormat.EXCEL.builder().setHeader().get();
 * </pre>
 *
 * <p>
 * This causes the parser to read the first record and use its values as column names.
 * </p>
 *
 * <p>
 * You can then call {@link CSVRecord#get(String)} with a column name.
 * </p>
 *
 * <pre>
 * String value = record.get("Col1");
 * </pre>
 *
 * <p>
 * This makes your code impervious to changes in column order in the CSV file.
 * </p>
 *
 * <h2>Serialization</h2>
 *
 * <p>
 * This class implements the {@link Serializable} interface with the following caveats:
 * </p>
 *
 * <ul>
 * <li>This class will no longer implement Serializable in 2.0.</li>
 * <li>Serialization is not supported from one version to the next.</li>
 * </ul>
 *
 * <p>
 * The {@code serialVersionUID} values are:
 * </p>
 *
 * <ul>
 * <li>Version 1.10.0: {@code 2L}</li>
 * <li>Version 1.9.0 through 1.0: {@code 1L}</li>
 * </ul>
 *
 * <h2>Notes</h2>
 *
 * <p>
 * This class is immutable.
 * </p>
 *
 * <p>
 * Not all settings are used for both parsing and writing.
 * </p>
 */
public final class CSVFormat implements Serializable {

    /**
     * Builds CSVFormat instances.
     *
     * @since 1.9.0
     */
    public static class Builder implements Supplier<CSVFormat> {

        /**
         * Creates a new default builder, as for {@link #RFC4180} but allowing empty lines.
         *
         * <p>
         * The {@link Builder} settings are:
         * </p>
         *
         * <ul>
         * <li>{@link Builder#setDelimiter(char) setDelimiter}{@code (',')}</li>
         * <li>{@link Builder#setQuote(char) setQuote}{@code ('"')}</li>
         * <li>{@link Builder#setRecordSeparator(String) setRecordSeparator}{@code ("\r\n")}</li>
         * <li>{@link Builder#setIgnoreEmptyLines(boolean) setIgnoreEmptyLines}{@code (true)}</li>
         * <li>{@link Builder#setDuplicateHeaderMode(DuplicateHeaderMode) setDuplicateHeaderMode}{@code (DuplicateHeaderMode.ALLOW_ALL)}</li>
         * <li>All other values take their Java defaults, {@code false} for booleans, {@code null} for object references.</li>
         * </ul>
         *
         * @return A new builder with the default settings.
         * @see Predefined#Default
         * @see DuplicateHeaderMode#ALLOW_ALL
         */
        public static Builder create() {
            // @formatter:off
            return new Builder()
                    .setDelimiter(Constants.COMMA)
                    .setQuote(Constants.DOUBLE_QUOTE_CHAR)
                    .setRecordSeparator(Constants.CRLF)
                    .setIgnoreEmptyLines(true)
                    .setDuplicateHeaderMode(DuplicateHeaderMode.ALLOW_ALL);
            // @formatter:on
        }

        /**
         * Creates a new builder from the given format.
         *
         * @param csvFormat The source format.
         * @return A new builder.
         */
        public static Builder create(final CSVFormat csvFormat) {
            return new Builder(csvFormat);
        }

        /**
         * Whether missing column names are allowed when parsing headers.
         */
        private boolean allowMissingColumnNames;

        /**
         * Whether printers flush before closing.
         */
        private boolean autoFlush;

        /**
         * The comment marker, or null if comments are disabled.
         */
        private Character commentMarker;

        /**
         * The string separating field values.
         */
        private String delimiter;

        /**
         * Read-only delimiter characters shared with formats built from this builder. Replaced when the delimiter changes.
         */
        private char[] delimiterChars;

        /**
         * How duplicate header names are handled.
         */
        private DuplicateHeaderMode duplicateHeaderMode;

        /**
         * The escape character, or null if no separate escape character is configured.
         */
        private Character escapeCharacter;

        /**
         * The comment lines to print before the header and data.
         */
        private String[] headerComments;

        /**
         * The column names, null if disabled, or an empty array to read names from the input.
         */
        private String[] headers;

        /**
         * Whether empty input lines are ignored.
         */
        private boolean ignoreEmptyLines;

        /**
         * Whether header names are matched ignoring case.
         */
        private boolean ignoreHeaderCase;

        /**
         * Whether surrounding spaces are ignored while parsing unquoted values.
         */
        private boolean ignoreSurroundingSpaces;

        /**
         * The string representing null values, or null if unset.
         */
        private String nullString;

        /**
         * The quote character, or null if quoting is disabled.
         */
        private Character quoteCharacter;

        /**
         * The cached null string enclosed in quote characters.
         */
        private String quotedNullString;

        /**
         * The quote policy for output and null-value parsing.
         */
        private QuoteMode quoteMode;

        /**
         * The separator written between records, or null if unset.
         */
        private String recordSeparator;

        /**
         * Whether to skip an input header when names are supplied and suppress the printed header.
         */
        private boolean skipHeaderRecord;

        /**
         * Whether end-of-file is accepted inside a quoted value.
         */
        private boolean lenientEof;

        /**
         * Whether data after the closing quote of a field is accepted.
         */
        private boolean trailingData;

        /**
         * Whether to write trailing delimiters and drop the resulting empty field when parsing.
         */
        private boolean trailingDelimiter;

        /**
         * Whether parsed and non-streamed printed values are trimmed.
         */
        private boolean trim;

        /**
         * The maximum number of rows to process, excluding the header row.
         */
        private long maxRows;

        /**
         * Creates a builder with Java default values for all settings.
         */
        private Builder() {
            // empty
        }

        /**
         * Creates a builder initialized from a format.
         *
         * @param csvFormat The source format.
         */
        private Builder(final CSVFormat csvFormat) {
            this.allowMissingColumnNames = csvFormat.allowMissingColumnNames;
            this.autoFlush = csvFormat.autoFlush;
            this.commentMarker = csvFormat.commentMarker;
            this.delimiter = csvFormat.delimiter;
            this.delimiterChars = csvFormat.delimiterChars;
            this.duplicateHeaderMode = csvFormat.duplicateHeaderMode;
            this.escapeCharacter = csvFormat.escapeCharacter;
            this.headerComments = csvFormat.headerComments;
            this.headers = csvFormat.headers;
            this.ignoreEmptyLines = csvFormat.ignoreEmptyLines;
            this.ignoreHeaderCase = csvFormat.ignoreHeaderCase;
            this.ignoreSurroundingSpaces = csvFormat.ignoreSurroundingSpaces;
            this.lenientEof = csvFormat.lenientEof;
            this.maxRows = csvFormat.maxRows;
            this.nullString = csvFormat.nullString;
            this.quoteCharacter = csvFormat.quoteCharacter;
            this.quoteMode = csvFormat.quoteMode;
            this.quotedNullString = csvFormat.quotedNullString;
            this.recordSeparator = csvFormat.recordSeparator;
            this.skipHeaderRecord = csvFormat.skipHeaderRecord;
            this.trailingData = csvFormat.trailingData;
            this.trailingDelimiter = csvFormat.trailingDelimiter;
            this.trim = csvFormat.trim;
        }

        /**
         * Builds a new CSVFormat instance.
         *
         * @return A new CSVFormat instance.
         * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
         * @deprecated Use {@link #get()}.
         */
        @Deprecated
        public CSVFormat build() {
            return get();
        }

        /**
         * Builds a new CSVFormat instance.
         *
         * @return A new CSVFormat instance.
         * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
         * @since 1.13.0
         */
        @Override
        public CSVFormat get() {
            return new CSVFormat(this);
        }

        /**
         * Sets whether all duplicate header names are allowed.
         *
         * <p>
         * A value of {@code true} selects {@link DuplicateHeaderMode#ALLOW_ALL}; {@code false} selects
         * {@link DuplicateHeaderMode#ALLOW_EMPTY}, which still permits duplicate null, empty, or blank names.
         * Allowing missing names while parsing is controlled separately by {@link #setAllowMissingColumnNames(boolean)}.
         * </p>
         *
         * @param allowDuplicateHeaderNames {@code true} to allow all duplicates, {@code false} to allow only duplicate missing names.
         * @return This instance.
         * @deprecated Use {@link #setDuplicateHeaderMode(DuplicateHeaderMode)}.
         */
        @Deprecated
        public Builder setAllowDuplicateHeaderNames(final boolean allowDuplicateHeaderNames) {
            setDuplicateHeaderMode(allowDuplicateHeaderNames ? DuplicateHeaderMode.ALLOW_ALL : DuplicateHeaderMode.ALLOW_EMPTY);
            return this;
        }

        /**
         * Sets the parser missing column names behavior, {@code true} to allow missing column names in the header line, {@code false} to cause an
         * {@link IllegalArgumentException} to be thrown.
         *
         * @param allowMissingColumnNames The missing column names behavior, {@code true} to allow missing column names in the header line, {@code false} to
         *                                cause an {@link IllegalArgumentException} to be thrown.
         * @return This instance.
         */
        public Builder setAllowMissingColumnNames(final boolean allowMissingColumnNames) {
            this.allowMissingColumnNames = allowMissingColumnNames;
            return this;
        }

        /**
         * Sets whether to flush on close.
         *
         * @param autoFlush whether to flush on close.
         * @return This instance.
         */
        public Builder setAutoFlush(final boolean autoFlush) {
            this.autoFlush = autoFlush;
            return this;
        }

        /**
         * Sets the comment marker character.
         *
         * <p>
         * The parser recognizes the comment marker only at the start of a record. A marker inside a quoted field is part of the field value.
         * </p>
         *
         * <p>
         * Comments are printed first, before headers.
         * </p>
         *
         * <p>
         * Use {@link #setCommentMarker(char)} or {@link #setCommentMarker(Character)} to set the comment marker written at the start of each comment line.
         * </p>
         *
         * <p>
         * If the comment marker is not set, then the header comments are ignored.
         * </p>
         *
         * <p>
         * For example:
         * </p>
         *
         * <pre>
         * builder.setCommentMarker('#').setHeaderComments("Generated by Apache Commons CSV", Instant.ofEpochMilli(0));
         * </pre>
         *
         * <p>
         * writes:
         * </p>
         *
         * <pre>
         *# Generated by Apache Commons CSV
         *# 1970-01-01T00:00:00Z
         *</pre>
         *
         * @param commentMarker The comment start marker.
         * @return This instance.
         * @throws IllegalArgumentException thrown if the specified character is a line break.
         * @see #setCommentMarker(Character)
         */
        public Builder setCommentMarker(final char commentMarker) {
            setCommentMarker(Character.valueOf(commentMarker));
            return this;
        }

        /**
         * Sets the comment marker character, use {@code null} to disable comments.
         *
         * <p>
         * The parser recognizes the comment marker only at the start of a record. A marker inside a quoted field is part of the field value.
         * </p>
         *
         * <p>
         * Comments are printed first, before headers.
         * </p>
         *
         * <p>
         * Use {@link #setCommentMarker(char)} or {@link #setCommentMarker(Character)} to set the comment marker written at the start of each comment line.
         * </p>
         *
         * <p>
         * If the comment marker is not set, then the header comments are ignored.
         * </p>
         *
         * <p>
         * For example:
         * </p>
         *
         * <pre>
         * builder.setCommentMarker('#').setHeaderComments("Generated by Apache Commons CSV", Instant.ofEpochMilli(0));
         * </pre>
         *
         * <p>
         * writes:
         * </p>
         *
         * <pre>
         *# Generated by Apache Commons CSV
         *# 1970-01-01T00:00:00Z
         *</pre>
         *
         * @param commentMarker The comment start marker, use {@code null} to disable.
         * @return This instance.
         * @throws IllegalArgumentException thrown if the specified character is a line break.
         */
        public Builder setCommentMarker(final Character commentMarker) {
            if (isLineBreak(commentMarker)) {
                throw new IllegalArgumentException("The comment start marker character cannot be a line break");
            }
            this.commentMarker = commentMarker;
            return this;
        }

        /**
         * Sets the delimiter character.
         *
         * @param delimiter The delimiter character.
         * @return This instance.
         * @throws IllegalArgumentException if the delimiter is a line break.
         */
        public Builder setDelimiter(final char delimiter) {
            return setDelimiter(String.valueOf(delimiter));
        }

        /**
         * Sets the delimiter string.
         *
         * @param delimiter The non-empty delimiter string.
         * @return This instance.
         * @throws IllegalArgumentException if the delimiter contains a line break or is empty.
         * @throws NullPointerException if the delimiter is {@code null}.
         */
        public Builder setDelimiter(final String delimiter) {
            if (containsLineBreak(delimiter)) {
                throw new IllegalArgumentException("The delimiter cannot be a line break");
            }
            if (delimiter.isEmpty()) {
                throw new IllegalArgumentException("The delimiter cannot be empty");
            }
            this.delimiter = delimiter;
            this.delimiterChars = delimiter.toCharArray();
            return this;
        }

        /**
         * Sets the duplicate header names behavior.
         *
         * @param duplicateHeaderMode The duplicate header names behavior.
         * @return This instance.
         * @throws NullPointerException if duplicateHeaderMode is null.
         * @since 1.10.0
         */
        public Builder setDuplicateHeaderMode(final DuplicateHeaderMode duplicateHeaderMode) {
            this.duplicateHeaderMode = Objects.requireNonNull(duplicateHeaderMode, "duplicateHeaderMode");
            return this;
        }

        /**
         * Sets the escape character.
         *
         * @param escapeCharacter The escape character.
         * @return This instance.
         * @throws IllegalArgumentException thrown if the specified character is a line break.
         */
        public Builder setEscape(final char escapeCharacter) {
            setEscape(Character.valueOf(escapeCharacter));
            return this;
        }

        /**
         * Sets the escape character.
         *
         * @param escapeCharacter The escape character.
         * @return This instance.
         * @throws IllegalArgumentException thrown if the specified character is a line break.
         */
        public Builder setEscape(final Character escapeCharacter) {
            if (isLineBreak(escapeCharacter)) {
                throw new IllegalArgumentException("The escape character cannot be a line break");
            }
            this.escapeCharacter = escapeCharacter;
            return this;
        }

        /**
         * Sets the header defined by the given {@link Enum} class.
         *
         * <p>
         * Example:
         * </p>
         *
         * <pre>
         * public enum HeaderEnum {
         *     Name, Email, Phone
         * }
         *
         * Builder builder = CSVFormat.DEFAULT.builder().setHeader(HeaderEnum.class);
         * </pre>
         *
         * <p>
         * The header is also used by the {@link CSVPrinter}.
         * </p>
         *
         * @param headerEnum The enum defining the header, {@code null} to disable the header, or an enum with no constants to read the header from the input.
         * @return This instance.
         */
        public Builder setHeader(final Class<? extends Enum<?>> headerEnum) {
            String[] header = null;
            if (headerEnum != null) {
                final Enum<?>[] enumValues = headerEnum.getEnumConstants();
                header = new String[enumValues.length];
                Arrays.setAll(header, i -> enumValues[i].name());
            }
            return setHeader(header);
        }

        /**
         * Sets the header from the result set metadata. The header can be parsed automatically from the input file with:
         *
         * <pre>
         * builder.setHeader();
         * </pre>
         *
         * or specified manually with:
         *
         * <pre>
         * builder.setHeader(resultSet);
         * </pre>
         *
         * <p>
         * The header is also used by the {@link CSVPrinter}.
         * </p>
         *
         * @param resultSet The result set whose column labels define the header, or {@code null} to disable the header.
         * @return This instance.
         * @throws SQLException if a database access error occurs or this method is called on a closed result set.
         */
        public Builder setHeader(final ResultSet resultSet) throws SQLException {
            return setHeader(resultSet != null ? resultSet.getMetaData() : null);
        }

        /**
         * Sets the header from the result set metadata. The header can be parsed automatically from the input file with:
         *
         * <pre>
         * builder.setHeader();
         * </pre>
         *
         * or specified manually with:
         *
         * <pre>
         * builder.setHeader(resultSetMetaData);
         * </pre>
         *
         * <p>
         * The header is also used by the {@link CSVPrinter}.
         * </p>
         *
         * @param resultSetMetaData The metadata whose column labels define the header, or {@code null} to disable the header.
         * @return This instance.
         * @throws SQLException if a database access error occurs or this method is called on a closed result set.
         */
        public Builder setHeader(final ResultSetMetaData resultSetMetaData) throws SQLException {
            String[] labels = null;
            if (resultSetMetaData != null) {
                final int columnCount = resultSetMetaData.getColumnCount();
                labels = new String[columnCount];
                for (int i = 0; i < columnCount; i++) {
                    labels[i] = resultSetMetaData.getColumnLabel(i + 1);
                }
            }
            return setHeader(labels);
        }

        /**
         * Sets the header to the given values. The header can be parsed automatically from the input file with:
         *
         * <pre>
         * builder.setHeader();
         * </pre>
         *
         * or specified manually with:
         *
         * <pre>
         * builder.setHeader("name", "email", "phone");
         * </pre>
         *
         * <p>
         * The header is also used by the {@link CSVPrinter}.
         * </p>
         *
         * <p>
         * This method keeps a copy of the input array.
         * </p>
         *
         * @param header The header, {@code null} if disabled, empty if parsed automatically, user-specified otherwise.
         * @return This instance.
         */
        public Builder setHeader(final String... header) {
            this.headers = CSVFormat.clone(header);
            return this;
        }

        /**
         * Sets the header comments to write before the CSV data.
         *
         * <p>
         * This setting is ignored by the parser.
         * </p>
         *
         * <p>
         * Comments are printed first, before headers.
         * </p>
         *
         * <p>
         * Use {@link #setCommentMarker(char)} or {@link #setCommentMarker(Character)} to set the comment marker written at the start of each comment line.
         * </p>
         *
         * <p>
         * If the comment marker is not set, then the header comments are ignored.
         * </p>
         *
         * <p>
         * For example:
         * </p>
         *
         * <pre>
         * builder.setCommentMarker('#').setHeaderComments("Generated by Apache Commons CSV", Instant.ofEpochMilli(0));
         * </pre>
         *
         * <p>
         * writes:
         * </p>
         *
         * <pre>
         *# Generated by Apache Commons CSV
         *# 1970-01-01T00:00:00Z
         *</pre>
         *
         * <p>
         * This method keeps a copy of the input array.
         * </p>
         *
         * @param headerComments The headerComments which will be printed by the Printer before the CSV data.
         * @return This instance.
         */
        public Builder setHeaderComments(final Object... headerComments) {
            this.headerComments = CSVFormat.clone(toStringArray(headerComments));
            return this;
        }

        /**
         * Sets the header comments to write before the CSV data.
         *
         * <p>
         * This setting is ignored by the parser.
         * </p>
         *
         * <p>
         * Comments are printed first, before headers.
         * </p>
         *
         * <p>
         * Use {@link #setCommentMarker(char)} or {@link #setCommentMarker(Character)} to set the comment marker written at the start of each comment line.
         * </p>
         *
         * <p>
         * If the comment marker is not set, then the header comments are ignored.
         * </p>
         *
         * <p>
         * For example:
         * </p>
         *
         * <pre>
         * builder.setCommentMarker('#').setHeaderComments("Generated by Apache Commons CSV", Instant.ofEpochMilli(0).toString());
         * </pre>
         *
         * <p>
         * writes:
         * </p>
         *
         * <pre>
         *# Generated by Apache Commons CSV
         *# 1970-01-01T00:00:00Z
         *</pre>
         *
         * <p>
         * This method keeps a copy of the input array.
         * </p>
         *
         * @param headerComments The headerComments which will be printed by the Printer before the CSV data.
         * @return This instance.
         */
        public Builder setHeaderComments(final String... headerComments) {
            this.headerComments = CSVFormat.clone(headerComments);
            return this;
        }

        /**
         * Sets the empty line skipping behavior, {@code true} to ignore the empty lines between the records, {@code false} to translate empty lines to empty
         * records.
         *
         * @param ignoreEmptyLines The empty line skipping behavior, {@code true} to ignore the empty lines between the records, {@code false} to translate
         *                         empty lines to empty records.
         * @return This instance.
         */
        public Builder setIgnoreEmptyLines(final boolean ignoreEmptyLines) {
            this.ignoreEmptyLines = ignoreEmptyLines;
            return this;
        }

        /**
         * Sets whether header names are matched ignoring case when parsing.
         *
         * @param ignoreHeaderCase Whether header names are matched ignoring case.
         * @return This instance.
         */
        public Builder setIgnoreHeaderCase(final boolean ignoreHeaderCase) {
            this.ignoreHeaderCase = ignoreHeaderCase;
            return this;
        }

        /**
         * Sets the parser trimming behavior, {@code true} to remove the surrounding spaces, {@code false} to leave the spaces as is.
         *
         * @param ignoreSurroundingSpaces The parser trimming behavior, {@code true} to remove the surrounding spaces, {@code false} to leave the spaces as is.
         * @return This instance.
         */
        public Builder setIgnoreSurroundingSpaces(final boolean ignoreSurroundingSpaces) {
            this.ignoreSurroundingSpaces = ignoreSurroundingSpaces;
            return this;
        }

        /**
         * Sets whether reading end-of-file is allowed even when input is malformed, helps Excel compatibility.
         *
         * @param lenientEof whether reading end-of-file is allowed even when input is malformed, helps Excel compatibility.
         * @return This instance.
         * @since 1.11.0
         */
        public Builder setLenientEof(final boolean lenientEof) {
            this.lenientEof = lenientEof;
            return this;
        }

        /**
         * Sets the maximum number of rows to process, excluding the header row.
         *
         * <p>
         * Values less than or equal to 0 mean no limit.
         * </p>
         *
         * @param maxRows The maximum number of rows to process, excluding the header row.
         * @return This instance.
         * @since 1.14.0
         */
        public Builder setMaxRows(final long maxRows) {
            this.maxRows = maxRows;
            return this;
        }

        /**
         * Sets the string used to represent {@code null} values.
         *
         * <p>
         * See {@link CSVFormat#getNullString()} for the conversion rules, including how quoting and escaping affect parsing. Leaving the null string unset does
         * not disable the conversion of unquoted empty fields to {@code null} with {@link QuoteMode#ALL_NON_NULL} or {@link QuoteMode#NON_NUMERIC}.
         * </p>
         *
         * @param nullString The null string, or {@code null} to leave the null string unset.
         * @return This instance.
         */
        public Builder setNullString(final String nullString) {
            this.nullString = nullString;
            return setQuotedNullString();
        }

        /**
         * Sets the quote character.
         *
         * @param quoteCharacter The quote character.
         * @return This instance.
         * @throws IllegalArgumentException If the quote character is a line break.
         */
        public Builder setQuote(final char quoteCharacter) {
            setQuote(Character.valueOf(quoteCharacter));
            return this;
        }

        /**
         * Sets the quote character, use {@code null} to disable.
         *
         * @param quoteCharacter The quote character, use {@code null} to disable.
         * @return This instance.
         * @throws IllegalArgumentException If the quote character is a line break.
         */
        public Builder setQuote(final Character quoteCharacter) {
            if (isLineBreak(quoteCharacter)) {
                throw new IllegalArgumentException("The quoteCharacter cannot be a line break");
            }
            this.quoteCharacter = quoteCharacter;
            return setQuotedNullString();
        }

        /**
         * Resets the quoted null string from the current settings, using double quotes if no quote character is configured.
         *
         * @return This instance.
         */
        private Builder setQuotedNullString() {
            final char quote = quoteCharacter != null ? quoteCharacter.charValue() : Constants.DOUBLE_QUOTE_CHAR.charValue();
            // Double the quote character inside the null marker, otherwise the quoted marker closes its own
            // encapsulation and the emitted token is invalid or spans several fields.
            final String marker = nullString != null ? nullString : "null";
            this.quotedNullString = quote + marker.replace(String.valueOf(quote), String.valueOf(quote) + quote) + quote;
            return this;
        }

        /**
         * Sets the quote policy used for output and null-value parsing.
         *
         * <p>
         * This policy also affects null-value parsing with {@link QuoteMode#ALL_NON_NULL} and {@link QuoteMode#NON_NUMERIC}.
         * See {@link CSVFormat#getNullString()} for details.
         * </p>
         *
         * @param quoteMode The quote policy, or {@code null} to use {@link QuoteMode#MINIMAL} for output.
         * @return This instance.
         */
        public Builder setQuoteMode(final QuoteMode quoteMode) {
            this.quoteMode = quoteMode;
            return this;
        }

        /**
         * Sets the record separator to use for output.
         *
         * <p>
         * <strong>Note:</strong> This setting is only used during printing and does not affect parsing. Parsing currently only works for inputs with '\n', '\r'
         * and "\r\n"
         * </p>
         *
         * @param recordSeparator The record separator to use for output.
         * @return This instance.
         */
        public Builder setRecordSeparator(final char recordSeparator) {
            this.recordSeparator = String.valueOf(recordSeparator);
            return this;
        }

        /**
         * Sets the record separator to use for output.
         *
         * <p>
         * <strong>Note:</strong> This setting is only used during printing and does not affect parsing. Parsing currently only works for inputs with '\n', '\r'
         * and "\r\n"
         * </p>
         *
         * @param recordSeparator The record separator to use for output.
         * @return This instance.
         */
        public Builder setRecordSeparator(final String recordSeparator) {
            this.recordSeparator = recordSeparator;
            return this;
        }

        /**
         * Sets whether to skip the header record.
         *
         * @param skipHeaderRecord whether to skip the header record.
         * @return This instance.
         */
        public Builder setSkipHeaderRecord(final boolean skipHeaderRecord) {
            this.skipHeaderRecord = skipHeaderRecord;
            return this;
        }

        /**
         * Sets whether reading trailing data is allowed in records, helps Excel compatibility.
         *
         * @param trailingData whether reading trailing data is allowed in records, helps Excel compatibility.
         * @return This instance.
         * @since 1.11.0
         */
        public Builder setTrailingData(final boolean trailingData) {
            this.trailingData = trailingData;
            return this;
        }

        /**
         * Sets whether to add a trailing delimiter.
         *
         * <p>
         * When writing, a delimiter is appended after the last value of each record. When reading, the empty field
         * that such a trailing delimiter produces is dropped so the output round-trips back to the original record;
         * a quoted empty trailing field ({@code ""}) is a real value rather than a trailing delimiter and is kept.
         * </p>
         *
         * <p>
         * This is unrelated to {@link #setTrailingData(boolean) trailing data}, which controls whether characters
         * after the closing quote of an encapsulated value are tolerated when reading.
         * </p>
         *
         * @param trailingDelimiter whether to add a trailing delimiter.
         * @return This instance.
         */
        public Builder setTrailingDelimiter(final boolean trailingDelimiter) {
            this.trailingDelimiter = trailingDelimiter;
            return this;
        }


        /**
         * Sets whether to trim leading and trailing blanks.
         *
         * @param trim whether to trim leading and trailing blanks.
         * @return This instance.
         * @see CSVFormat#getTrim()
         */
        public Builder setTrim(final boolean trim) {
            this.trim = trim;
            return this;
        }
    }

    /**
     * Enumerates predefined formats.
     *
     * @since 1.2
     */
    public enum Predefined {

        /**
         * The DEFAULT predefined format.
         *
         * @see CSVFormat#DEFAULT
         */
        Default(DEFAULT),

        /**
         * The EXCEL predefined format.
         *
         * @see CSVFormat#EXCEL
         */
        Excel(EXCEL),

        /**
         * The INFORMIX_UNLOAD predefined format.
         *
         * @since 1.3
         * @see CSVFormat#INFORMIX_UNLOAD
         */
        InformixUnload(INFORMIX_UNLOAD),

        /**
         * The INFORMIX_UNLOAD_CSV predefined format.
         *
         * @since 1.3
         * @see CSVFormat#INFORMIX_UNLOAD_CSV
         */
        InformixUnloadCsv(INFORMIX_UNLOAD_CSV),

        /**
         * The MONGODB_CSV predefined format.
         *
         * @since 1.7
         * @see CSVFormat#MONGODB_CSV
         */
        MongoDBCsv(MONGODB_CSV),

        /**
         * The MONGODB_TSV predefined format.
         *
         * @since 1.7
         * @see CSVFormat#MONGODB_TSV
         */
        MongoDBTsv(MONGODB_TSV),

        /**
         * The MYSQL predefined format.
         *
         * @see CSVFormat#MYSQL
         */
        MySQL(MYSQL),

        /**
         * The ORACLE predefined format.
         *
         * @see CSVFormat#ORACLE
         */
        Oracle(ORACLE),

        /**
         * The POSTGRESQL_CSV predefined format.
         *
         * @since 1.5
         * @see CSVFormat#POSTGRESQL_CSV
         */
        PostgreSQLCsv(POSTGRESQL_CSV),

        /**
         * The POSTGRESQL_TEXT predefined format.
         *
         * @see CSVFormat#POSTGRESQL_TEXT
         */
        PostgreSQLText(POSTGRESQL_TEXT),

        /**
         * The RFC4180 predefined format.
         *
         * @see CSVFormat#RFC4180
         */
        RFC4180(CSVFormat.RFC4180),

        /**
         * The TDF predefined format.
         *
         * @see CSVFormat#TDF
         */
        TDF(CSVFormat.TDF);

        /**
         * The format represented by this enum constant.
         */
        private final CSVFormat format;

        /**
         * Creates a predefined format constant.
         *
         * @param format The represented format.
         */
        Predefined(final CSVFormat format) {
            this.format = format;
        }

        /**
         * Gets the format.
         *
         * @return The format.
         */
        public CSVFormat getFormat() {
            return format;
        }
    }

    /**
     * Standard Comma Separated Value format, as for {@link #RFC4180} but allowing empty lines.
     *
     * <p>
     * The {@link Builder} settings are:
     * </p>
     *
     * <ul>
     * <li>{@link Builder#setDelimiter(char) setDelimiter}{@code (',')}</li>
     * <li>{@link Builder#setQuote(char) setQuote}{@code ('"')}</li>
     * <li>{@link Builder#setRecordSeparator(String) setRecordSeparator}{@code ("\r\n")}</li>
     * <li>{@link Builder#setIgnoreEmptyLines(boolean) setIgnoreEmptyLines}{@code (true)}</li>
     * <li>{@link Builder#setDuplicateHeaderMode(DuplicateHeaderMode) setDuplicateHeaderMode}{@code (DuplicateHeaderMode.ALLOW_ALL)}</li>
     * </ul>
     *
     * @see Predefined#Default
     * @see DuplicateHeaderMode#ALLOW_ALL
     */
    public static final CSVFormat DEFAULT = new CSVFormat(Builder.create());

    /**
     * <a href="https://support.microsoft.com/en-us/excel/get-started/import-or-export-text-txt-or-csv-files">Microsoft Excel</a> file
     * format (using a comma as the value delimiter). Note that the actual value delimiter used by Excel is locale-dependent, it might be necessary to customize
     * this format to accommodate your regional settings.
     *
     * <p>
     * For example for parsing or generating a CSV file on a French system the following format will be used:
     * </p>
     *
     * <pre>
     * CSVFormat format = CSVFormat.EXCEL.builder().setDelimiter(';').get();
     * </pre>
     *
     * <p>
     * The {@link Builder} settings are the {@link #DEFAULT} <em>with</em>:
     * </p>
     *
     * <ul>
     * <li>{@link Builder#setDelimiter(char) setDelimiter}{@code (',')}</li>
     * <li>{@link Builder#setQuote(char) setQuote}{@code ('"')}</li>
     * <li>{@link Builder#setRecordSeparator(String) setRecordSeparator}{@code ("\r\n")}</li>
     * <li>{@link Builder#setDuplicateHeaderMode(DuplicateHeaderMode) setDuplicateHeaderMode}{@code (DuplicateHeaderMode.ALLOW_ALL)}</li>
     * <li>{@link Builder#setIgnoreEmptyLines(boolean) setIgnoreEmptyLines}{@code (false)}</li>
     * <li>{@link Builder#setAllowMissingColumnNames(boolean) setAllowMissingColumnNames}{@code (true)}</li>
     * <li>{@link Builder#setTrailingData(boolean) setTrailingData}{@code (true)}</li>
     * <li>{@link Builder#setLenientEof(boolean) setLenientEof}{@code (true)}</li>
     * </ul>
     *
     * <p>
     * Compared with {@link #RFC4180}, this format allows missing column names, trailing data after quoted values, and end-of-file inside quoted values.
     * </p>
     *
     * @see Predefined#Excel
     * @see DuplicateHeaderMode#ALLOW_ALL
     * @see <a href="https://support.microsoft.com/en-us/excel/get-started/import-or-export-text-txt-or-csv-files">Microsoft Excel</a>
     */
    // @formatter:off
    public static final CSVFormat EXCEL = DEFAULT.builder()
            .setIgnoreEmptyLines(false)
            .setAllowMissingColumnNames(true)
            .setTrailingData(true)
            .setLenientEof(true)
            .get();
    // @formatter:on

    /**
     * Pipe-delimited format for the Informix {@code UNLOAD} statement.
     *
     * <p>
     * Records are separated by LF. Values are double quoted when needed, and special characters are escaped with {@code '\\'}.
     * No null string is configured.
     * </p>
     *
     * <p>
     * The {@link Builder} settings are the {@link #DEFAULT} <em>with</em>:
     * </p>
     *
     * <ul>
     * <li>{@link Builder#setDelimiter(char) setDelimiter}{@code ('|')}</li>
     * <li>{@link Builder#setEscape(char) setEscape}{@code ('\\')}</li>
     * <li>{@link Builder#setQuote(char) setQuote}{@code ('\"')}</li>
     * <li>{@link Builder#setRecordSeparator(char) setRecordSeparator}{@code ('\n')}</li>
     * </ul>
     *
     * @since 1.3
     * @see Predefined#InformixUnload
     * @see <a href="https://www.ibm.com/docs/en/informix-servers/14.10.0?topic=statements-unload-statement">Informix UNLOAD statement</a>
     */
    // @formatter:off
    public static final CSVFormat INFORMIX_UNLOAD = DEFAULT.builder()
            .setDelimiter(Constants.PIPE)
            .setEscape(Constants.BACKSLASH)
            .setQuote(Constants.DOUBLE_QUOTE_CHAR)
            .setRecordSeparator(Constants.LF)
            .get();
    // @formatter:on

    /**
     * Comma-delimited format for the Informix {@code UNLOAD} statement.
     *
     * <p>
     * Records are separated by LF. Values are double quoted when needed, and embedded double quotes are doubled.
     * No separate escape character or null string is configured.
     * </p>
     *
     * <p>
     * The {@link Builder} settings are the {@link #DEFAULT} <em>with</em>:
     * </p>
     *
     * <ul>
     * <li>{@link Builder#setDelimiter(char) setDelimiter}{@code (',')}</li>
     * <li>{@link Builder#setQuote(char) setQuote}{@code ('\"')}</li>
     * <li>{@link Builder#setRecordSeparator(char) setRecordSeparator}{@code ('\n')}</li>
     * </ul>
     *
     * @since 1.3
     * @see Predefined#InformixUnloadCsv
     * @see <a href="https://www.ibm.com/docs/en/informix-servers/14.10.0?topic=statements-unload-statement">Informix UNLOAD statement</a>
     */
    // @formatter:off
    public static final CSVFormat INFORMIX_UNLOAD_CSV = DEFAULT.builder()
            .setDelimiter(Constants.COMMA)
            .setQuote(Constants.DOUBLE_QUOTE_CHAR)
            .setRecordSeparator(Constants.LF)
            .get();
    // @formatter:on

    /**
     * CSV format used by MongoDB's {@code mongoexport --type=csv} command.
     *
     * <p>
     * <strong>Parsing is not supported yet.</strong>
     * </p>
     *
     * <p>
     * This is a comma-delimited format. Values are double quoted only if needed and special characters are escaped with {@code '"'}. A header line with field
     * names is expected.
     * </p>
     *
     * <p>
     * As of 2024-04-05, the MongoDB documentation for {@code mongoimport} states:
     * </p>
     *
     * <blockquote>The csv parser accepts that data that complies with <a href="https://datatracker.ietf.org/doc/html/rfc4180">RFC-4180</a>. As a result,
     * backslashes are not a valid escape character. If you use double-quotes to enclose fields in the CSV data, you must escape internal double-quote marks
     * by prepending another double-quote.</blockquote>
     *
     * <p>
     * The {@link Builder} settings are the {@link #DEFAULT} <em>with</em>:
     * </p>
     *
     * <ul>
     * <li>{@link Builder#setDelimiter(char) setDelimiter}{@code (',')}</li>
     * <li>{@link Builder#setEscape(char) setEscape}{@code ('"')}</li>
     * <li>{@link Builder#setQuote(char) setQuote}{@code ('"')}</li>
     * <li>{@link Builder#setQuoteMode(QuoteMode) setQuoteMode}{@code (QuoteMode.MINIMAL)}</li>
     * </ul>
     *
     * @since 1.7
     * @see Predefined#MongoDBCsv
     * @see QuoteMode#MINIMAL
     * @see <a href="https://www.mongodb.com/docs/database-tools/mongoexport/#std-option-mongoexport.--type">MongoDB <code>mongoexport --type</code> option</a>
     */
    // @formatter:off
    public static final CSVFormat MONGODB_CSV = DEFAULT.builder()
            .setDelimiter(Constants.COMMA)
            .setEscape(Constants.DOUBLE_QUOTE_CHAR)
            .setQuote(Constants.DOUBLE_QUOTE_CHAR)
            .setQuoteMode(QuoteMode.MINIMAL)
            .get();
    // @formatter:off

    /**
     * Tab-separated values (TSV) with CSV-style quoting.
     *
     * <p>
     * <strong>Parsing is not supported yet.</strong>
     * </p>
     *
     * <p>
     * Commons CSV separates fields with tabs, encloses fields in double quotes when needed, and doubles embedded double quotes.
     * </p>
     *
     * <p>
     * MongoDB's {@code mongoimport --type=tsv} splits records at line feeds and fields at tabs, even inside quotes.
     * Use this format with {@code mongoimport} only when no field requires quoting.
     * If the first line contains field names, pass {@code --headerline} to {@code mongoimport}.
     * </p>
     *
     * <p>
     * The {@link Builder} settings are the {@link #DEFAULT} <em>with</em>:
     * </p>
     *
     * <ul>
     * <li>{@link Builder#setDelimiter(char) setDelimiter}{@code ('\t')}</li>
     * <li>{@link Builder#setEscape(char) setEscape}{@code ('"')}</li>
     * <li>{@link Builder#setQuote(char) setQuote}{@code ('"')}</li>
     * <li>{@link Builder#setQuoteMode(QuoteMode) setQuoteMode}{@code (QuoteMode.MINIMAL)}</li>
     * <li>{@link Builder#setSkipHeaderRecord(boolean) setSkipHeaderRecord}{@code (false)}</li>
     * </ul>
     *
     * @since 1.7
     * @see Predefined#MongoDBTsv
     * @see QuoteMode#MINIMAL
     * @see <a href="https://www.mongodb.com/docs/database-tools/mongoimport/#std-option-mongoimport.--type">MongoDB <code>mongoimport --type</code> option</a>
     */
    // @formatter:off
    public static final CSVFormat MONGODB_TSV = DEFAULT.builder()
            .setDelimiter(Constants.TAB)
            .setEscape(Constants.DOUBLE_QUOTE_CHAR)
            .setQuote(Constants.DOUBLE_QUOTE_CHAR)
            .setQuoteMode(QuoteMode.MINIMAL)
            .setSkipHeaderRecord(false)
            .get();
    // @formatter:off

    /**
     * Default <a href="https://dev.mysql.com/doc/refman/8.0/en/mysqldump-delimited-text.html">MySQL</a>
     * format used by the {@code SELECT INTO OUTFILE} and {@code LOAD DATA INFILE} operations.
     *
     * <p>
     * This is a tab-delimited format with an LF character as the line separator. Values are not quoted and special
     * characters are escaped with {@code '\\'}. The default NULL string is {@code "\\N"}.
     * </p>
     *
     * <p>
     * The {@link Builder} settings are the {@link #DEFAULT} <em>with</em>:
     * </p>
     *
     * <ul>
     * <li>{@link Builder#setDelimiter(char) setDelimiter}{@code ('\t')}</li>
     * <li>{@link Builder#setEscape(char) setEscape}{@code ('\\')}</li>
     * <li>{@link Builder#setIgnoreEmptyLines(boolean) setIgnoreEmptyLines}{@code (false)}</li>
     * <li>{@link Builder#setQuote(Character) setQuote}{@code (null)}</li>
     * <li>{@link Builder#setRecordSeparator(char) setRecordSeparator}{@code ('\n')}</li>
     * <li>{@link Builder#setNullString(String) setNullString}{@code ("\\N")}</li>
     * <li>{@link Builder#setQuoteMode(QuoteMode) setQuoteMode}{@code (QuoteMode.ALL_NON_NULL)}</li>
     * </ul>
     *
     * @see Predefined#MySQL
     * @see QuoteMode#ALL_NON_NULL
     * @see <a href="https://dev.mysql.com/doc/refman/8.0/en/mysqldump-delimited-text.html">MySQL</a>
     */
    // @formatter:off
    public static final CSVFormat MYSQL = DEFAULT.builder()
            .setDelimiter(Constants.TAB)
            .setEscape(Constants.BACKSLASH)
            .setIgnoreEmptyLines(false)
            .setQuote(null)
            .setRecordSeparator(Constants.LF)
            .setNullString(Constants.SQL_NULL_STRING)
            .setQuoteMode(QuoteMode.ALL_NON_NULL)
            .get();
    // @formatter:off

    /**
     * Default
     * <a href="https://docs.oracle.com/en/database/oracle/oracle-database/26/sutil/oracle-sql-loader-control-file-contents.html#GUID-D1762699-8154-40F6-90DE-EFB8EB6A9AB0">Oracle</a>
     * format used by the SQL*Loader utility.
     *
     * <p>
     * This is a comma-delimited format with the system line separator as the record separator. Values are double quoted when needed, and special
     * characters are escaped with {@code '\\'}. The default null string is {@code "\\N"}. Values are trimmed.
     * </p>
     *
     * <p>
     * The {@link Builder} settings are the {@link #DEFAULT} <em>with</em>:
     * </p>
     *
     * <ul>
     * <li>{@link Builder#setDelimiter(char) setDelimiter}{@code (',')} // default is {@code FIELDS TERMINATED BY ','}</li>
     * <li>{@link Builder#setEscape(char) setEscape}{@code ('\\')}</li>
     * <li>{@link Builder#setIgnoreEmptyLines(boolean) setIgnoreEmptyLines}{@code (false)}</li>
     * <li>{@link Builder#setQuote(char) setQuote}{@code ('"')} // default is {@code OPTIONALLY ENCLOSED BY '"'}</li>
     * <li>{@link Builder#setNullString(String) setNullString}{@code ("\\N")}</li>
     * <li>{@link Builder#setTrim(boolean) setTrim}{@code (true)}</li>
     * <li>{@link Builder#setRecordSeparator(String) setRecordSeparator}{@code (System.lineSeparator())}</li>
     * <li>{@link Builder#setQuoteMode(QuoteMode) setQuoteMode}{@code (QuoteMode.MINIMAL)}</li>
     * </ul>
     *
     * @since 1.6
     * @see Predefined#Oracle
     * @see QuoteMode#MINIMAL
     * @see <a href="https://docs.oracle.com/en/database/oracle/oracle-database/26/sutil/oracle-sql-loader-control-file-contents.html#GUID-D1762699-8154-40F6-90DE-EFB8EB6A9AB0">Oracle CSV Format Specification</a>
     */
    // @formatter:off
    public static final CSVFormat ORACLE = DEFAULT.builder()
            .setDelimiter(Constants.COMMA)
            .setEscape(Constants.BACKSLASH)
            .setIgnoreEmptyLines(false)
            .setQuote(Constants.DOUBLE_QUOTE_CHAR)
            .setNullString(Constants.SQL_NULL_STRING)
            .setTrim(true)
            .setRecordSeparator(System.lineSeparator())
            .setQuoteMode(QuoteMode.MINIMAL)
            .get();
    // @formatter:off

    /**
     * Default <a href="https://www.postgresql.org/docs/current/sql-copy.html">PostgreSQL CSV</a> format used by the {@code COPY} operation.
     *
     * <p>
     * This is a comma-delimited format with an LF character as the line separator. Values are double quoted and special
     * characters are not escaped. The default NULL string is {@code ""}.
     * </p>
     *
     * <p>
     * The {@link Builder} settings are the {@link #DEFAULT} <em>with</em>:
     * </p>
     *
     * <ul>
     * <li>{@link Builder#setDelimiter(char) setDelimiter}{@code (',')}</li>
     * <li>{@link Builder#setEscape(Character) setEscape}{@code (null)}</li>
     * <li>{@link Builder#setIgnoreEmptyLines(boolean) setIgnoreEmptyLines}{@code (false)}</li>
     * <li>{@link Builder#setQuote(char) setQuote}{@code ('"')}</li>
     * <li>{@link Builder#setRecordSeparator(char) setRecordSeparator}{@code ('\n')}</li>
     * <li>{@link Builder#setNullString(String) setNullString}{@code ("")}</li>
     * <li>{@link Builder#setQuoteMode(QuoteMode) setQuoteMode}{@code (QuoteMode.ALL_NON_NULL)}</li>
     * </ul>
     *
     * @since 1.5
     * @see Predefined#PostgreSQLCsv
     * @see QuoteMode#ALL_NON_NULL
     * @see <a href="https://www.postgresql.org/docs/current/sql-copy.html">PostgreSQL CSV</a>
     */
    // @formatter:off
    public static final CSVFormat POSTGRESQL_CSV = DEFAULT.builder()
            .setDelimiter(Constants.COMMA)
            .setEscape(null)
            .setIgnoreEmptyLines(false)
            .setQuote(Constants.DOUBLE_QUOTE_CHAR)
            .setRecordSeparator(Constants.LF)
            .setNullString(Constants.EMPTY)
            .setQuoteMode(QuoteMode.ALL_NON_NULL)
            .get();
    // @formatter:off

    /**
     * Default <a href="https://www.postgresql.org/docs/current/sql-copy.html">PostgreSQL Text</a> format used by the {@code COPY} operation.
     *
     * <p>
     * This is a tab-delimited format with an LF character as the line separator. Values are not quoted and special
     * characters are escaped with {@code '\\'}. The default NULL string is {@code "\\N"}.
     * </p>
     *
     * <p>
     * The {@link Builder} settings are the {@link #DEFAULT} <em>with</em>:
     * </p>
     *
     * <ul>
     * <li>{@link Builder#setDelimiter(char) setDelimiter}{@code ('\t')}</li>
     * <li>{@link Builder#setEscape(char) setEscape}{@code ('\\')}</li>
     * <li>{@link Builder#setIgnoreEmptyLines(boolean) setIgnoreEmptyLines}{@code (false)}</li>
     * <li>{@link Builder#setQuote(Character) setQuote}{@code (null)}</li>
     * <li>{@link Builder#setRecordSeparator(char) setRecordSeparator}{@code ('\n')}</li>
     * <li>{@link Builder#setNullString(String) setNullString}{@code ("\\N")}</li>
     * <li>{@link Builder#setQuoteMode(QuoteMode) setQuoteMode}{@code (QuoteMode.ALL_NON_NULL)}</li>
     * </ul>
     *
     * @since 1.5
     * @see Predefined#PostgreSQLText
     * @see QuoteMode#ALL_NON_NULL
     * @see <a href="https://www.postgresql.org/docs/current/sql-copy.html">PostgreSQL Text</a>
     */
    // @formatter:off
    public static final CSVFormat POSTGRESQL_TEXT = DEFAULT.builder()
            .setDelimiter(Constants.TAB)
            .setEscape(Constants.BACKSLASH)
            .setIgnoreEmptyLines(false)
            .setQuote(null)
            .setRecordSeparator(Constants.LF)
            .setNullString(Constants.SQL_NULL_STRING)
            .setQuoteMode(QuoteMode.ALL_NON_NULL)
            .get();
    // @formatter:off

    /**
     * Comma separated format as defined by <a href="https://datatracker.ietf.org/doc/html/rfc4180">RFC 4180</a>.
     *
     * <p>
     * The {@link Builder} settings are the {@link #DEFAULT} <em>with</em>:
     * </p>
     *
     * <ul>
     * <li>{@link Builder#setDelimiter(char) setDelimiter}{@code (',')}</li>
     * <li>{@link Builder#setQuote(char) setQuote}{@code ('"')}</li>
     * <li>{@link Builder#setRecordSeparator(String) setRecordSeparator}{@code ("\r\n")}</li>
     * <li>{@link Builder#setIgnoreEmptyLines(boolean) setIgnoreEmptyLines}{@code (false)}</li>
     * </ul>
     *
     * @see Predefined#RFC4180
     * @see <a href="https://datatracker.ietf.org/doc/html/rfc4180">RFC 4180</a>
     */
    public static final CSVFormat RFC4180 = DEFAULT.builder().setIgnoreEmptyLines(false).get();

    /**
     * The serialization version identifier.
     */
    private static final long serialVersionUID = 2L;

    /**
     * Tab-delimited format (<a href="https://en.wikipedia.org/wiki/Tab-separated_values">TDF</a>).
     *
     * <p>
     * The {@link Builder} settings are the {@link #DEFAULT} <em>with</em>:
     * </p>
     *
     * <ul>
     * <li>{@link Builder#setDelimiter(char) setDelimiter}{@code ('\t')}</li>
     * <li>{@link Builder#setIgnoreSurroundingSpaces(boolean) setIgnoreSurroundingSpaces}{@code (true)}</li>
     * </ul>
     *
     * @see Predefined#TDF
     * @see <a href="https://en.wikipedia.org/wiki/Tab-separated_values">TDF</a>
     */
    // @formatter:off
    public static final CSVFormat TDF = DEFAULT.builder()
            .setDelimiter(Constants.TAB)
            .setIgnoreSurroundingSpaces(true)
            .get();
    // @formatter:on

    /**
     * Null-safe clone of an array.
     *
     * @param <T>    The array element type.
     * @param values The source array.
     * @return The cloned array.
     */
    @SafeVarargs
    static <T> T[] clone(final T... values) {
        return values == null ? null : values.clone();
    }

    /**
     * Returns true if the given string contains the search char.
     *
     * @param source   The string to check.
     * @param searchCh The character to search.
     * @return {@code true} if {@code source} contains {@code searchCh}.
     */
    private static boolean contains(final String source, final char searchCh) {
        return Objects.requireNonNull(source, "source").indexOf(searchCh) >= 0;
    }

    /**
     * Returns true if the given string contains a line break character.
     *
     * @param source The string to check.
     * @return {@code true} if {@code source} contains CR or LF.
     */
    private static boolean containsLineBreak(final String source) {
        return contains(source, Constants.CR) || contains(source, Constants.LF);
    }

    /**
     * Creates a null-safe copy of the given instance.
     *
     * @param format The source format, which may be null.
     * @return A copy of the given instance or null if the input is null.
     */
    static CSVFormat copy(final CSVFormat format) {
        return format != null ? format.copy() : null;
    }

    /**
     * Tests whether a value is null or empty after {@link String#trim()}.
     *
     * @param value The value to test.
     * @return Whether the value is null, empty, or contains only characters removed by {@link String#trim()}.
     */
    static boolean isBlank(final String value) {
        return value == null || value.trim().isEmpty();
    }

    /**
     * Tests whether every character of the delimiter stays itself when individually escaped and read back. The letters used by control-character escape
     * sequences ({@code r}, {@code n}, {@code t}, {@code b}, {@code f}) unescape to the control character, not to the letter, so a delimiter containing one of
     * them cannot have a straddling prefix escaped losslessly and keeps the historical unescaped output.
     *
     * @param delimiter The delimiter characters.
     * @return Whether each delimiter character can be escaped without changing its value when parsed.
     */
    private static boolean isDelimiterStraddleEscapable(final char[] delimiter) {
        for (final char ch : delimiter) {
            if (ch == 'r' || ch == 'n' || ch == 't' || ch == 'b' || ch == 'f') {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns true if the given character is a line break character.
     *
     * @param c The character to check.
     * @return true if {@code c} is a line break character.
     */
    private static boolean isLineBreak(final char c) {
        return c == Constants.LF || c == Constants.CR;
    }

    /**
     * Returns true if the given character is a line break character.
     *
     * @param c The character to check, may be null.
     * @return true if {@code c} is a line break character (and not null).
     */
    private static boolean isLineBreak(final Character c) {
        return c != null && isLineBreak(c.charValue()); // Explicit unboxing is intentional
    }

    /**
     * Tests whether {@link String#trim()} removes the character.
     *
     * @param ch The character to test.
     * @return Whether the character is at most U+0020.
     */
    private static boolean isTrimChar(final char ch) {
        return ch <= Constants.SP;
    }

    /**
     * Tests whether {@link String#trim()} removes the character at the specified position.
     *
     * @param charSequence The character sequence.
     * @param pos The position to test.
     * @return Whether the character at the position is at most U+0020.
     */
    private static boolean isTrimChar(final CharSequence charSequence, final int pos) {
        return isTrimChar(charSequence.charAt(pos));
    }

    /**
     * Creates a new CSV format with the specified delimiter.
     *
     * <p>
     * Use this method if you want to create a CSVFormat from scratch. All settings except the delimiter take their Java defaults:
     * {@code null}, {@code false}, or zero.
     * </p>
     *
     * @param delimiter The char used for value separation, must not be a line break character.
     * @return A new CSV format.
     * @throws IllegalArgumentException if the delimiter is a line break character.
     * @see #DEFAULT
     * @see #RFC4180
     * @see #MYSQL
     * @see #EXCEL
     * @see #TDF
     */
    public static CSVFormat newFormat(final char delimiter) {
        return new CSVFormat(new Builder().setDelimiter(delimiter));
    }

    /**
     * Converts an object array to strings, preserving null elements.
     *
     * @param values The values to convert, which may be null.
     * @return A new string array, or null if the input is null.
     */
    static String[] toStringArray(final Object[] values) {
        if (values == null) {
            return null;
        }
        final String[] strings = new String[values.length];
        Arrays.setAll(strings, i -> Objects.toString(values[i], null));
        return strings;
    }

    /**
     * Trims leading and trailing characters as defined by {@link String#trim()}.
     *
     * @param charSequence The character sequence to trim.
     * @return The trimmed sequence, or the original sequence if no trimming is required.
     */
    static CharSequence trim(final CharSequence charSequence) {
        if (charSequence instanceof String) {
            return ((String) charSequence).trim();
        }
        final int count = charSequence.length();
        int len = count;
        int pos = 0;

        while (pos < len && isTrimChar(charSequence, pos)) {
            pos++;
        }
        while (pos < len && isTrimChar(charSequence, len - 1)) {
            len--;
        }
        return pos > 0 || len < count ? charSequence.subSequence(pos, len) : charSequence;
    }

    /**
     * Gets one of the predefined formats from {@link CSVFormat.Predefined}.
     *
     * @param format The case-sensitive enum constant name, such as {@code "Default"} or {@code "Excel"}.
     * @return The corresponding predefined format.
     * @throws IllegalArgumentException If the name does not match a predefined enum constant.
     * @throws NullPointerException If the name is {@code null}.
     * @since 1.2
     */
    public static CSVFormat valueOf(final String format) {
        return CSVFormat.Predefined.valueOf(format).getFormat();
    }

    /**
     * How duplicate headers are handled.
     */
    private final DuplicateHeaderMode duplicateHeaderMode;

    /**
     * Whether missing column names are allowed when parsing the header line.
     */
    private final boolean allowMissingColumnNames;

    /**
     * Whether to flush on close.
     */
    private final boolean autoFlush;

    /**
     * Set to null if commenting is disabled.
     */
    private final Character commentMarker;

    /**
     * The string delimiting the values (typically ";", "," or "\t").
     */
    private final String delimiter;

    /**
     * Read-only delimiter characters shared by format copies for printing. Never exposed to callers.
     */
    private transient char[] delimiterChars;

    /**
     * Set to null if escaping is disabled.
     */
    private final Character escapeCharacter;

    /**
     * Array of header column names.
     */
    private final String[] headers;

    /**
     * Array of header comment lines.
     */
    private final String[] headerComments;

    /**
     * Whether empty lines between records are ignored when parsing input.
     */
    private final boolean ignoreEmptyLines;

    /**
     * Should ignore header names case.
     */
    private final boolean ignoreHeaderCase;

    /**
     * Whether leading and trailing spaces around values are ignored.
     */
    private final boolean ignoreSurroundingSpaces;

    /**
     * The string to be used for null values.
     */
    private final String nullString;

    /**
     * Set to null if quoting is disabled.
     */
    private final Character quoteCharacter;

    /**
     * The cached quoted null string, using double quotes when no quote character is configured.
     */
    private final String quotedNullString;

    /**
     * The quote policy for output and null-value parsing.
     */
    private final QuoteMode quoteMode;

    /**
     * For output.
     */
    private final String recordSeparator;

    /**
     * Whether to skip the header record.
     */
    private final boolean skipHeaderRecord;

    /**
     * Whether reading end-of-file is allowed even when input is malformed, helps Excel compatibility.
     */
    private final boolean lenientEof;

    /**
     * Whether reading trailing data is allowed in records, helps Excel compatibility.
     */
    private final boolean trailingData;

    /**
     * Whether to add a trailing delimiter.
     */
    private final boolean trailingDelimiter;

    /**
     * Whether to trim leading and trailing blanks.
     */
    private final boolean trim;

    /**
     * The maximum number of rows to process, excluding the header row.
     */
    private final long maxRows;

    /**
     * The monitor used to serialize writes, recreated after deserialization.
     */
    private transient Object writeLock = new Object();

    /**
     * Creates a new CSV format from the specified builder.
     *
     * @param builder The builder to use.
     * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
     */
    private CSVFormat(final Builder builder) {
        this.allowMissingColumnNames = builder.allowMissingColumnNames;
        this.autoFlush = builder.autoFlush;
        this.commentMarker = builder.commentMarker;
        this.delimiter = builder.delimiter;
        this.delimiterChars = builder.delimiterChars;
        this.duplicateHeaderMode = builder.duplicateHeaderMode;
        this.escapeCharacter = builder.escapeCharacter;
        this.headerComments = builder.headerComments;
        this.headers = builder.headers;
        this.ignoreEmptyLines = builder.ignoreEmptyLines;
        this.ignoreHeaderCase = builder.ignoreHeaderCase;
        this.ignoreSurroundingSpaces = builder.ignoreSurroundingSpaces;
        this.lenientEof = builder.lenientEof;
        this.maxRows = builder.maxRows;
        this.nullString = builder.nullString;
        this.quoteCharacter = builder.quoteCharacter;
        this.quoteMode = builder.quoteMode;
        this.quotedNullString = builder.quotedNullString;
        this.recordSeparator = builder.recordSeparator;
        this.skipHeaderRecord = builder.skipHeaderRecord;
        this.trailingData = builder.trailingData;
        this.trailingDelimiter = builder.trailingDelimiter;
        this.trim = builder.trim;
        validate();
    }

    /**
     * Appends a character to the output.
     *
     * @param c The value to append.
     * @param appendable The output.
     * @throws IOException If an I/O error occurs.
     */
    private void append(final char c, final Appendable appendable) throws IOException {
        // try {
        appendable.append(c);
        // } catch (final IOException e) {
        // throw new UncheckedIOException(e);
        // }
    }

    /**
     * Appends a character sequence to the output.
     *
     * @param csq The value to append.
     * @param appendable The output.
     * @throws IOException If an I/O error occurs.
     */
    private void append(final CharSequence csq, final Appendable appendable) throws IOException {
        // try {
        appendable.append(csq);
        // } catch (final IOException e) {
        // throw new UncheckedIOException(e);
        // }
    }

    /**
     * Creates a new Builder for this instance.
     *
     * @return A new Builder.
     */
    public Builder builder() {
        return Builder.create(this);
    }

    /**
     * Creates a copy of this instance.
     *
     * @return A copy of this instance.
     */
    CSVFormat copy() {
        return builder().get();
    }

    /**
     * Tests whether appending the delimiter after {@code charSeq} would let the parser match the delimiter starting inside the value. This happens with a
     * multi-character delimiter when the value ends with a straddling prefix of it (for delimiter {@code ||}, a value ending in {@code |} followed by the
     * delimiter yields {@code |||}, which the greedy lexer splits one character early). Such a value must be encapsulated so the field boundary is unambiguous.
     *
     * @param charSeq The value to test.
     * @param delimiter The delimiter characters.
     * @param delimiterLength The number of delimiter characters.
     * @return Whether a delimiter match would start inside the value.
     */
    private boolean endsWithDelimiterPrefix(final CharSequence charSeq, final char[] delimiter, final int delimiterLength) {
        return indexOfDelimiterPrefix(charSeq, delimiter, delimiterLength) >= 0;
    }

    @Override
    public boolean equals(final Object obj) {
        if (this == obj) {
            return true;
        }
        if (obj == null || getClass() != obj.getClass()) {
            return false;
        }
        final CSVFormat other = (CSVFormat) obj;
        return allowMissingColumnNames == other.allowMissingColumnNames && autoFlush == other.autoFlush &&
                Objects.equals(commentMarker, other.commentMarker) && Objects.equals(delimiter, other.delimiter) &&
                duplicateHeaderMode == other.duplicateHeaderMode && Objects.equals(escapeCharacter, other.escapeCharacter) &&
                Arrays.equals(headerComments, other.headerComments) && Arrays.equals(headers, other.headers) &&
                ignoreEmptyLines == other.ignoreEmptyLines && ignoreHeaderCase == other.ignoreHeaderCase &&
                ignoreSurroundingSpaces == other.ignoreSurroundingSpaces && lenientEof == other.lenientEof && maxRows == other.maxRows &&
                Objects.equals(nullString, other.nullString) && Objects.equals(quoteCharacter, other.quoteCharacter) && quoteMode == other.quoteMode &&
                Objects.equals(recordSeparator, other.recordSeparator) &&
                skipHeaderRecord == other.skipHeaderRecord && trailingData == other.trailingData && trailingDelimiter == other.trailingDelimiter &&
                trim == other.trim;
    }

    /**
     * Appends the configured escape character followed by the given character.
     *
     * @param c The character to escape.
     * @param appendable The output.
     * @throws IOException If an I/O error occurs.
     */
    private void escape(final char c, final Appendable appendable) throws IOException {
        append(escapeCharacter.charValue(), appendable); // Explicit unboxing is intentional
        append(c, appendable);
    }

    /**
     * Formats the specified values using this format.
     *
     * <p>
     * When a comment marker is configured, the result starts with any configured header comments. Unless {@link #getSkipHeaderRecord()} is {@code true},
     * it then includes the configured header. The supplied values follow as one record, with the final record separator removed. Any configured trailing
     * delimiter is retained. Empty first fields follow the same rules as {@link #printRecord(Appendable, Object...)}.
     * </p>
     *
     * @param values The values to format.
     * @return The formatted output without its final record separator.
     * @throws java.io.UncheckedIOException If an I/O error occurs while reading a streamed value.
     */
    public String format(final Object... values) {
        return Uncheck.get(() -> format_(values));
    }

    /**
     * Formats values and any configured header comments and header, removing the final record separator.
     *
     * @param values The values to format.
     * @return The formatted output without its final record separator.
     * @throws IOException If an I/O error occurs while reading a streamed value.
     */
    private String format_(final Object... values) throws IOException {
        final StringBuilder out = new StringBuilder();
        if (headers == null && headerComments == null) {
            // The buffer belongs to this call, so there is no need to construct a printer or lock the shared format.
            printRecordValues(out, Objects.requireNonNull(values, "values"));
            if (trailingDelimiter) {
                out.append(delimiter);
            }
        } else {
            try (CSVPrinter csvPrinter = new CSVPrinter(out, this)) {
                csvPrinter.printRecord(values);
            }
            if (recordSeparator != null) {
                out.setLength(out.length() - recordSeparator.length());
            }
        }
        return out.toString();
    }

    /**
     * Gets whether all duplicate header names are allowed.
     *
     * <p>
     * A return value of {@code false} does not distinguish {@link DuplicateHeaderMode#ALLOW_EMPTY} from
     * {@link DuplicateHeaderMode#DISALLOW}. Use {@link #getDuplicateHeaderMode()} to determine whether duplicate missing names are allowed.
     * </p>
     *
     * @return {@code true} if the duplicate header mode is {@link DuplicateHeaderMode#ALLOW_ALL}, {@code false} otherwise.
     * @since 1.7
     * @deprecated Use {@link #getDuplicateHeaderMode()}.
     */
    @Deprecated
    public boolean getAllowDuplicateHeaderNames() {
        return duplicateHeaderMode == DuplicateHeaderMode.ALLOW_ALL;
    }

    /**
     * Gets whether missing column names are allowed when parsing the header line.
     *
     * @return {@code true} if missing column names are allowed when parsing the header line, {@code false} to throw an {@link IllegalArgumentException}.
     */
    public boolean getAllowMissingColumnNames() {
        return allowMissingColumnNames;
    }

    /**
     * Gets whether to flush on close.
     *
     * @return whether to flush on close.
     * @since 1.6
     */
    public boolean getAutoFlush() {
        return autoFlush;
    }

    /**
     * Gets the comment marker character, {@code null} disables comments.
     *
     * <p>
     * The parser recognizes the comment marker only at the start of a record. A marker inside a quoted field is part of the field value.
     * </p>
     *
     * <p>
     * Comments are printed first, before headers.
     * </p>
     *
     * <p>
     * Use {@link Builder#setCommentMarker(char)} or {@link Builder#setCommentMarker(Character)} to set the comment marker written at the start of each comment
     * line.
     * </p>
     *
     * <p>
     * If the comment marker is not set, then the header comments are ignored.
     * </p>
     *
     * <p>
     * For example:
     * </p>
     *
     * <pre>
     * builder.setCommentMarker('#').setHeaderComments("Generated by Apache Commons CSV", Instant.ofEpochMilli(0));
     * </pre>
     *
     * <p>
     * writes:
     * </p>
     *
     * <pre>
     *# Generated by Apache Commons CSV
     *# 1970-01-01T00:00:00Z
     *</pre>
     *
     * @return The comment start marker, may be {@code null}.
     */
    public Character getCommentMarker() {
        return commentMarker;
    }

    /**
     * Gets the first character delimiting the values (typically ';', ',' or '\t').
     *
     * @return The first delimiter character.
     * @deprecated Use {@link #getDelimiterString()}.
     */
    @Deprecated
    public char getDelimiter() {
        return delimiter.charAt(0);
    }

    /**
     * Gets the delimiter characters (typically ";", "," or "\t").
     *
     * @return The delimiter.
     */
    char[] getDelimiterCharArray() {
        return delimiter.toCharArray();
    }

    /**
     * Gets the delimiter string (typically ";", "," or "\t").
     *
     * @return The delimiter.
     * @since 1.9.0
     */
    public String getDelimiterString() {
        return delimiter;
    }

    /**
     * Gets how duplicate headers are handled.
     *
     * @return if duplicate header values are allowed, allowed conditionally, or disallowed.
     * @since 1.10.0
     */
    public DuplicateHeaderMode getDuplicateHeaderMode() {
        return duplicateHeaderMode;
    }

    /**
     * Gets the escape character.
     *
     * @return The escape character, may be {@code 0}.
     */
    char getEscapeChar() {
        return escapeCharacter != null ? escapeCharacter.charValue() : 0; // Explicit unboxing is intentional
    }

    /**
     * Gets the escape character.
     *
     * @return The escape character, may be {@code null}.
     */
    public Character getEscapeCharacter() {
        return escapeCharacter;
    }

    /**
     * Gets a copy of the header array.
     *
     * @return A copy of the header array; {@code null} if disabled, the empty array if to be read from the file.
     */
    public String[] getHeader() {
        return headers != null ? headers.clone() : null;
    }

    /**
     * Gets a copy of the header comment array to write before the CSV data.
     *
     * <p>
     * This setting is ignored by the parser.
     * </p>
     *
     * <p>
     * Comments are printed first, before headers.
     * </p>
     *
     * <p>
     * Use {@link Builder#setCommentMarker(char)} or {@link Builder#setCommentMarker(Character)} to set the comment marker written at the start of each comment
     * line.
     * </p>
     *
     * <p>
     * If the comment marker is not set, then the header comments are ignored.
     * </p>
     *
     * <p>
     * For example:
     * </p>
     *
     * <pre>
     * builder.setCommentMarker('#').setHeaderComments("Generated by Apache Commons CSV", Instant.ofEpochMilli(0));
     * </pre>
     *
     * <p>
     * writes:
     * </p>
     *
     * <pre>
     *# Generated by Apache Commons CSV
     *# 1970-01-01T00:00:00Z
     *</pre>
     *
     * @return A copy of the header comment array; {@code null} if disabled.
     */
    public String[] getHeaderComments() {
        return headerComments != null ? headerComments.clone() : null;
    }

    /**
     * Gets whether empty lines between records are ignored when parsing input.
     *
     * @return {@code true} if empty lines between records are ignored, {@code false} if they are turned into empty records.
     */
    public boolean getIgnoreEmptyLines() {
        return ignoreEmptyLines;
    }

    /**
     * Gets whether header names will be accessed ignoring case when parsing input.
     *
     * @return {@code true} if header names cases are ignored, {@code false} if they are case-sensitive.
     * @since 1.3
     */
    public boolean getIgnoreHeaderCase() {
        return ignoreHeaderCase;
    }

    /**
     * Gets whether spaces around values are ignored when parsing input.
     *
     * @return {@code true} if spaces around values are ignored, {@code false} if they are treated as part of the value.
     */
    public boolean getIgnoreSurroundingSpaces() {
        return ignoreSurroundingSpaces;
    }

    /**
     * Gets whether reading end-of-file is allowed even when input is malformed, helps Excel compatibility.
     *
     * @return whether reading end-of-file is allowed even when input is malformed, helps Excel compatibility.
     * @since 1.11.0
     */
    public boolean getLenientEof() {
        return lenientEof;
    }

    /**
     * Gets the maximum number of rows to process, excluding the header row.
     *
     * <p>
     * Values less than or equal to 0 mean no limit.
     * </p>
     *
     * @return The maximum number of rows to process, excluding the header row.
     * @since 1.14.0
     */
    public long getMaxRows() {
        return maxRows;
    }

    /**
     * Gets the string used to represent {@code null} values.
     *
     * <p>
     * When reading, a value equal to this string after parsing and trimming is converted to {@code null}, unless the parser decoded an escape sequence using
     * the configured escape character. Doubled quote characters are handled separately and do not by themselves prevent null conversion.
     * With {@link QuoteMode#ALL_NON_NULL} or {@link QuoteMode#NON_NUMERIC}, a quoted value equal to this string is also preserved as a string.
     * </p>
     *
     * <p>
     * When no null string is configured, {@link QuoteMode#ALL_NON_NULL} and {@link QuoteMode#NON_NUMERIC} still convert unquoted empty fields to {@code null}.
     * Other empty fields remain empty strings.
     * </p>
     *
     * <p>
     * When writing, {@code null} values use the configured null string, or an empty value if no null string is configured. With {@link QuoteMode#ALL}, a
     * configured null string is enclosed in quote characters and embedded quote characters are doubled. Double quotes are used if no quote character is
     * configured. Other characters in the null string are not escaped, so a null string containing escape sequences may not round-trip.
     * </p>
     *
     * @return The null string, or {@code null} if no null string is configured.
     * @see #getQuoteMode()
     */
    public String getNullString() {
        return nullString;
    }

    /**
     * Gets the character used to encapsulate values containing special characters.
     *
     * @return The quoteChar character, may be {@code null}.
     */
    public Character getQuoteCharacter() {
        return quoteCharacter;
    }

    /**
     * Gets the quote policy used for output and null-value parsing.
     *
     * <p>
     * This policy also affects null-value parsing with {@link QuoteMode#ALL_NON_NULL} and {@link QuoteMode#NON_NUMERIC}.
     * See {@link CSVFormat#getNullString()} for details.
     * </p>
     *
     * @return The quote policy, or {@code null} if unset, in which case output uses {@link QuoteMode#MINIMAL}.
     */
    public QuoteMode getQuoteMode() {
        return quoteMode;
    }

    /**
     * Gets the record separator delimiting output records.
     *
     * @return The record separator.
     */
    public String getRecordSeparator() {
        return recordSeparator;
    }

    /**
     * Gets whether to skip the header record.
     *
     * @return whether to skip the header record.
     */
    public boolean getSkipHeaderRecord() {
        return skipHeaderRecord;
    }

    /**
     * Gets whether reading trailing data is allowed in records, helps Excel compatibility.
     *
     * @return whether reading trailing data is allowed in records, helps Excel compatibility.
     * @since 1.11.0
     */
    public boolean getTrailingData() {
        return trailingData;
    }

    /**
     * Gets whether to add a trailing delimiter.
     *
     * <p>
     * When writing, a delimiter is appended after the last value of each record. When reading, the empty field
     * that such a trailing delimiter produces is dropped so the output round-trips back to the original record;
     * a quoted empty trailing field ({@code ""}) is a real value rather than a trailing delimiter and is kept.
     * </p>
     *
     * <p>
     * This is unrelated to {@link #getTrailingData() trailing data}, which controls whether characters after the
     * closing quote of an encapsulated value are tolerated when reading.
     * </p>
     *
     * @return whether to add a trailing delimiter.
     * @since 1.3
     */
    public boolean getTrailingDelimiter() {
        return trailingDelimiter;
    }

    /**
     * Gets whether to trim leading and trailing characters as defined by {@link String#trim()}.
     *
     * <p>
     * Trimming applies to parsed values, including quoted values, and to non-streamed values written by {@link #print(Object, Appendable, boolean)}.
     * Values supplied by a {@link Reader} or {@link InputStream} are not trimmed when writing.
     * </p>
     *
     * @return Whether trimming is enabled.
     */
    public boolean getTrim() {
        return trim;
    }

    @Override
    public int hashCode() {
        final int prime = 31;
        int result = 1;
        result = prime * result + Arrays.hashCode(headerComments);
        result = prime * result + Arrays.hashCode(headers);
        result = prime * result + Objects.hash(allowMissingColumnNames, autoFlush, commentMarker, delimiter, duplicateHeaderMode, escapeCharacter,
                ignoreEmptyLines, ignoreHeaderCase, ignoreSurroundingSpaces, lenientEof, maxRows, nullString, quoteCharacter, quoteMode,
                recordSeparator, skipHeaderRecord, trailingData, trailingDelimiter, trim);
        return result;
    }

    /**
     * Returns the index within {@code charSeq} where a straddling prefix of the delimiter begins, or -1 if the value does not end with one. Every character
     * from the returned index to the end of the value takes part in a delimiter match that would start inside the value once the delimiter is appended, so an
     * escaping printer must escape each of them individually. See {@link #endsWithDelimiterPrefix(CharSequence, char[], int)}.
     *
     * @param charSeq The value to test.
     * @param delimiter The delimiter characters.
     * @param delimiterLength The number of delimiter characters.
     * @return The start of the straddling prefix, or -1 if there is none.
     */
    private int indexOfDelimiterPrefix(final CharSequence charSeq, final char[] delimiter, final int delimiterLength) {
        if (delimiterLength < 2) {
            return -1;
        }
        final int len = charSeq.length();
        for (int start = Math.max(0, len - delimiterLength + 1); start < len; start++) {
            boolean match = true;
            for (int j = 0; j < delimiterLength; j++) {
                final int idx = start + j;
                final char c = idx < len ? charSeq.charAt(idx) : delimiter[idx - len];
                if (c != delimiter[j]) {
                    match = false;
                    break;
                }
            }
            if (match) {
                return start;
            }
        }
        return -1;
    }

    /**
     * Tests whether comments are supported by this format.
     *
     * <p>
     * The parser recognizes the comment marker only at the start of a record. A marker inside a quoted field is part of the field value.
     * </p>
     *
     * @return {@code true} if comments are supported, {@code false} otherwise.
     */
    public boolean isCommentMarkerSet() {
        return commentMarker != null;
    }

    /**
     * Tests whether the next characters constitute a delimiter
     *
     * @param ch0             The first char (index 0).
     * @param charSeq         The match char sequence.
     * @param startIndex      where start to match.
     * @param delimiter       The delimiter.
     * @param delimiterLength The delimiter length.
     * @return true if the match is successful.
     */
    private boolean isDelimiter(final char ch0, final CharSequence charSeq, final int startIndex, final char[] delimiter, final int delimiterLength) {
        if (ch0 != delimiter[0]) {
            return false;
        }
        final int len = charSeq.length();
        if (startIndex + delimiterLength > len) {
            return false;
        }
        for (int i = 1; i < delimiterLength; i++) {
            if (charSeq.charAt(startIndex + i) != delimiter[i]) {
                return false;
            }
        }
        return true;
    }

    /**
     * Tests whether escapes are being processed.
     *
     * @return {@code true} if escapes are processed.
     */
    public boolean isEscapeCharacterSet() {
        return escapeCharacter != null;
    }

    /**
     * Tests whether the quote policy encapsulates values only when needed, which is also the policy when none is set.
     *
     * @return {@code true} if the {@link QuoteMode} is {@link QuoteMode#MINIMAL} or unset.
     */
    private boolean isMinimalQuoteMode() {
        return quoteMode == null || quoteMode == QuoteMode.MINIMAL;
    }

    /**
     * Tests whether a null string has been defined.
     *
     * @return {@code true} if a nullString is defined.
     */
    public boolean isNullStringSet() {
        return nullString != null;
    }

    /**
     * Tests whether a quoteChar has been defined.
     *
     * @return {@code true} if a quoteChar is defined.
     */
    public boolean isQuoteCharacterSet() {
        return quoteCharacter != null;
    }

    /**
     * Applies the configured row limit to a stream.
     *
     * @param <T> The element type.
     * @param stream The stream to limit.
     * @return The limited stream, or the original stream if no limit is configured.
     */
    <T> IOStream<T> limit(final IOStream<T> stream) {
        return useMaxRows() ? stream.limit(getMaxRows()) : stream;
    }

    /**
     * Parses the specified content.
     *
     * <p>
     * Call {@link CSVParser#close()} to close the reader, even after reading all records.
     * If parser construction fails, the caller remains responsible for closing the reader.
     * </p>
     *
     * <p>
     * See also the static parse methods on {@link CSVParser}.
     * </p>
     *
     * @param reader The reader containing CSV data.
     * @return A parser over a stream of {@link CSVRecord}s.
     * @throws IllegalArgumentException If the header contains missing or duplicate names prohibited by this format.
     * @throws IOException If an I/O error occurs.
     * @throws CSVException Thrown on invalid input.
     */
    public CSVParser parse(final Reader reader) throws IOException {
        return CSVParser.builder().setReader(reader).setFormat(this).get();
    }

    /**
     * Prints to the specified output.
     *
     * <p>
     * See also {@link CSVPrinter}.
     * </p>
     *
     * <p>
     * If construction fails, the caller retains responsibility for closing the supplied output.
     * </p>
     *
     * @param out The output.
     * @return A printer to an output.
     * @throws IOException thrown if the optional header cannot be printed.
     */
    public CSVPrinter print(final Appendable out) throws IOException {
        return new CSVPrinter(out, this);
    }

    /**
     * Prints to the specified {@code File} with given {@code Charset}.
     *
     * <p>
     * See also {@link CSVPrinter}.
     * </p>
     *
     * <p>
     * If printer construction fails, an attempt is made to close the internally opened writer. The construction I/O exception, runtime exception,
     * or error is rethrown unchanged, with any distinct closing failure suppressed unless suppression is disabled. The file may contain partial output
     * after a failure.
     * After successful construction, the caller must close the returned printer.
     * </p>
     *
     * @param out     The output.
     * @param charset A charset.
     * @return A printer to an output.
     * @throws IOException If the output cannot be opened or the optional header comments or header cannot be printed.
     * @since 1.5
     */
    public CSVPrinter print(final File out, final Charset charset) throws IOException {
        return print(out.toPath(), charset);
    }

    /**
     * Prints the input as Base64, enclosing it in quotes if a quote character is configured.
     *
     * @param inputStream The binary data to read.
     * @param out The output.
     * @param newRecord Whether this is the first value in a record.
     * @throws IOException If an I/O error occurs.
     */
    private void print(final InputStream inputStream, final Appendable out, final boolean newRecord) throws IOException {
        // InputStream is never null here
        // There is nothing to escape when quoting is used which is the default.
        if (!newRecord) {
            append(getDelimiterString(), out);
        }
        final boolean quoteCharacterSet = isQuoteCharacterSet();
        if (quoteCharacterSet) {
            append(getQuoteCharacter().charValue(), out); // Explicit unboxing is intentional
        }
        // Stream the input to the output without reading or holding the whole value in memory.
        // AppendableOutputStream cannot "close" an Appendable.
        CloseableUtils.use(Base64.getEncoder().wrap(new AppendableOutputStream<>(out)), outputStream -> IOUtils.copy(inputStream, outputStream));
        if (quoteCharacterSet) {
            append(getQuoteCharacter().charValue(), out); // Explicit unboxing is intentional
        }
    }

    /**
     * Prints the {@code value} as the next value on the line to {@code out}.
     *
     * <p>
     * The value is escaped or encapsulated according to this format. This method can be used without creating a {@link CSVPrinter}.
     * A delimiter is written before the value unless {@code newRecord} is {@code true}. With quoting enabled in {@link QuoteMode#MINIMAL} mode, this method
     * quotes an empty first field because it may be the only field. Use {@link #printRecord(Appendable, Object...)} to supply the entire record.
     * </p>
     *
     * <p>
     * A {@link Reader} supplies character data, and an {@link InputStream} supplies binary data that is Base64-encoded. These streamed values are not trimmed.
     * Reader values are quoted whenever a quote character is set unless the quote mode is {@link QuoteMode#NONE}. InputStream values are quoted whenever a
     * quote character is set. Other values use their {@link CharSequence} content or string representation, trimmed if {@link #getTrim()} is {@code true}.
     * Null values use the rules described by {@link #getNullString()}.
     * </p>
     *
     * <p>
     * Caller-supplied readers, input streams, and the output remain open. For binary values, finalization of the Base64 encoder is attempted even if
     * copying fails. A copying failure is preserved, with any distinct finalization failure suppressed unless suppression is disabled. A finalization
     * failure after successful copying is propagated unchanged. Output may be incomplete after a failure.
     * </p>
     *
     * @param value The value to output.
     * @param out Where to print the value.
     * @param newRecord Whether this is the first value in a record.
     * @throws IOException If an I/O error occurs.
     * @since 1.4
     */
    public void print(final Object value, final Appendable out, final boolean newRecord) throws IOException {
        synchronized (writeLock) {
            if (printRecordValue(value, out, newRecord)) {
                printQuotedEmpty(out);
            }
        }
    }

    /**
     * Prints a field of a record, deferring the quotes around an empty first field in minimal mode.
     *
     * <p>
     * The caller owns the output buffer or serializes writes with the format's write lock or the printer's record lock.
     * </p>
     *
     * @param value The value to output.
     * @param out Where to print the value.
     * @param newRecord Whether this is the first field.
     * @return Whether the caller must invoke {@link #printQuotedEmpty(Appendable)} if the record ends here.
     * @throws IOException If an I/O error occurs.
     */
    boolean printRecordValue(final Object value, final Appendable out, final boolean newRecord) throws IOException {
        // Only call CharSequence.toString() if you have to, helps GC-free use cases.
        CharSequence charSequence;
        if (value == null) {
            // https://issues.apache.org/jira/browse/CSV-203
            if (nullString == null) {
                charSequence = Constants.EMPTY;
            } else if (QuoteMode.ALL == quoteMode) {
                charSequence = quotedNullString;
            } else {
                charSequence = nullString;
            }
        } else if (value instanceof CharSequence) {
            charSequence = (CharSequence) value;
        } else if (value instanceof Reader) {
            print((Reader) value, out, newRecord);
            return false;
        } else if (value instanceof InputStream) {
            print((InputStream) value, out, newRecord);
            return false;
        } else {
            charSequence = value.toString();
        }
        charSequence = getTrim() ? trim(charSequence) : charSequence;
        final int len = charSequence.length();
        if (!newRecord) {
            out.append(getDelimiterString());
        } else if (len == 0 && isQuoteCharacterSet() && isMinimalQuoteMode()) {
            // A following delimiter keeps the line non-empty. Other quote modes have their own null handling (CSV-203).
            return true;
        }
        if (value == null) {
            out.append(charSequence);
        } else if (isQuoteCharacterSet()) {
            printWithQuotes(value, charSequence, out);
        } else if (isEscapeCharacterSet()) {
            printWithEscapes(charSequence, out);
        } else {
            out.append(charSequence, 0, len);
        }
        return false;
    }

    /**
     * Prints to the specified {@code Path} with given {@code Charset}, returns a {@code CSVPrinter} which the caller MUST close.
     *
     * <p>
     * See also {@link CSVPrinter}.
     * </p>
     *
     * <p>
     * If printer construction fails, an attempt is made to close the internally opened writer. The construction I/O exception, runtime exception,
     * or error is rethrown unchanged, with any distinct closing failure suppressed unless suppression is disabled. The file may contain partial output
     * after a failure.
     * After successful construction, the caller must close the returned printer.
     * </p>
     *
     * @param out     The output.
     * @param charset A charset.
     * @return A printer to an output.
     * @throws IOException If the output cannot be opened or the optional header comments or header cannot be printed.
     * @since 1.5
     */
    @SuppressWarnings("resource")
    public CSVPrinter print(final Path out, final Charset charset) throws IOException {
        final Writer writer = Files.newBufferedWriter(out, charset);
        try {
            return print(writer);
        } catch (final IOException | RuntimeException | Error failure) {
            CloseableUtils.closeSuppressing(writer, failure);
            throw failure;
        }
    }

    /**
     * Prints character data without trimming it.
     *
     * @param reader The character data to read.
     * @param out The output.
     * @param newRecord Whether this is the first value in a record.
     * @throws IOException If an I/O error occurs.
     */
    private void print(final Reader reader, final Appendable out, final boolean newRecord) throws IOException {
        // Reader is never null here
        if (!newRecord) {
            append(getDelimiterString(), out);
        }
        if (isQuoteCharacterSet()) {
            printWithQuotes(reader, out);
        } else if (isEscapeCharacterSet()) {
            printWithEscapes(reader, out);
        } else if (out instanceof Writer) {
            IOUtils.copyLarge(reader, (Writer) out);
        } else if (out instanceof StringBuilder) {
            // Keep reading full buffers even after a short read when format() builds a record in memory.
            try (StringBuilderWriter writer = new StringBuilderWriter((StringBuilder) out)) {
                IOUtils.copyLarge(reader, writer);
            }
        } else {
            IOUtils.copy(reader, out);
        }
    }

    /**
     * Prints to the {@link System#out}.
     *
     * <p>
     * See also {@link CSVPrinter}.
     * </p>
     *
     * @return A printer to {@link System#out}.
     * @throws IOException thrown if the optional header cannot be printed.
     * @since 1.5
     */
    public CSVPrinter printer() throws IOException {
        return new CSVPrinter(System.out, this);
    }

    /**
     * Outputs the trailing delimiter (if set) followed by the record separator (if set).
     *
     * @param appendable where to write.
     * @throws IOException If an I/O error occurs.
     * @since 1.4
     */
    public void println(final Appendable appendable) throws IOException {
        synchronized (writeLock) {
            if (getTrailingDelimiter()) {
                append(getDelimiterString(), appendable);
            }
            if (recordSeparator != null) {
                append(recordSeparator, appendable);
            }
        }
    }

    /**
     * Writes the quote pair for a single empty field so readers that ignore empty lines retain the record.
     * The same locking rules apply as for {@link #printRecordValue(Object, Appendable, boolean)}.
     *
     * @param out Where to print the quotes.
     * @throws IOException If an I/O error occurs.
     */
    void printQuotedEmpty(final Appendable out) throws IOException {
        final char quote = quoteCharacter.charValue();
        out.append(quote);
        out.append(quote);
    }

    /**
     * Prints the given {@code values} to {@code appendable} as a single record.
     *
     * <p>
     * Values are printed according to {@link #print(Object, Appendable, boolean)}. Quoting and escaping depend on this format; with quoting enabled, embedded
     * line breaks can remain literal characters inside quoted values. This method then calls {@link #println(Appendable)} to append any configured trailing
     * delimiter and record separator, so the caller does not need to call it separately.
     * </p>
     *
     * <p>
     * With quoting enabled in {@link QuoteMode#MINIMAL} mode, an empty first field is quoted only when it is the sole field. This also applies to values
     * that are empty after conversion and trimming, including empty null markers. For {@link Reader} and {@link InputStream} values, see
     * {@link #print(Object, Appendable, boolean)}.
     * </p>
     *
     * @param appendable Where to write.
     * @param values The values to output.
     * @throws IOException If an I/O error occurs.
     * @since 1.4
     */
    public void printRecord(final Appendable appendable, final Object... values) throws IOException {
        synchronized (writeLock) {
            printRecordValues(appendable, values);
            println(appendable);
        }
    }

    /**
     * Prints the fields to a caller-owned or locked output, omitting any trailing delimiter and record separator.
     *
     * @param appendable Where to write.
     * @param values The values to output.
     * @throws IOException If an I/O error occurs.
     */
    private void printRecordValues(final Appendable appendable, final Object[] values) throws IOException {
        for (int i = 0; i < values.length; i++) {
            if (printRecordValue(values[i], appendable, i == 0) && values.length == 1) {
                printQuotedEmpty(appendable);
            }
        }
    }

    /**
     * Prints a character sequence using the configured escape character, which must be set.
     *
     * @param charSeq The character sequence to print.
     * @param appendable The output.
     * @throws IOException If an I/O error occurs.
     */
    private void printWithEscapes(final CharSequence charSeq, final Appendable appendable) throws IOException {
        int start = 0;
        int pos = 0;
        final int end = charSeq.length();
        final char[] delimArray = delimiterChars;
        final int delimLength = delimArray.length;
        final char escape = getEscapeChar();
        final boolean quoteSet = isQuoteCharacterSet();
        final char quote = quoteSet ? getQuoteCharacter().charValue() : 0;
        final boolean commentMarkerSet = isCommentMarkerSet();
        final char commentChar = commentMarkerSet ? commentMarker.charValue() : 0; // Explicit unboxing is intentional
        // A value ending in a straddling prefix of the delimiter must have every character of that prefix escaped:
        // appended after the bare prefix, the delimiter would match one character early on read and shift the field
        // boundary. This mirrors the endsWithDelimiterPrefix encapsulation in printWithQuotes.
        final int prefixIndex = isDelimiterStraddleEscapable(delimArray) ? indexOfDelimiterPrefix(charSeq, delimArray, delimLength) : -1;
        final int straddleStart = prefixIndex >= 0 ? prefixIndex : end;
        while (pos < end) {
            char c = charSeq.charAt(pos);
            final boolean isDelimiterStart = isDelimiter(c, charSeq, pos, delimArray, delimLength);
            final boolean isCr = c == Constants.CR;
            final boolean isLf = c == Constants.LF;
            // A leading comment marker would be read back as a comment, so escape it.
            final boolean isComment = commentMarkerSet && pos == 0 && c == commentChar;
            if (isCr || isLf || c == escape || quoteSet && c == quote || isDelimiterStart || isComment || pos >= straddleStart) {
                // write out segment up until this char
                if (pos > start) {
                    appendable.append(charSeq, start, pos);
                }
                if (isLf) {
                    c = 'n';
                } else if (isCr) {
                    c = 'r';
                }
                escape(c, appendable);
                if (isDelimiterStart) {
                    // The entire delimiter matched, so its remaining characters need not be read from the input again.
                    for (int i = 1; i < delimLength; i++) {
                        pos++;
                        escape(delimArray[i], appendable);
                    }
                }
                start = pos + 1; // start on the current char after this one
            }
            pos++;
        }

        // write last segment
        if (pos > start) {
            appendable.append(charSeq, start, pos);
        }
    }

    /**
     * Prints character data using the configured escape character, which must be set.
     *
     * @param reader The character data to read.
     * @param appendable The output.
     * @throws IOException If an I/O error occurs.
     */
    private void printWithEscapes(final Reader reader, final Appendable appendable) throws IOException {
        int start = 0;
        int pos = 0;
        @SuppressWarnings("resource") // Temp reader on input reader.
        final ExtendedBufferedReader bufferedReader = new ExtendedBufferedReader(reader);
        final char[] delimArray = delimiterChars;
        final int delimLength = delimArray.length;
        final char escape = getEscapeChar();
        final boolean quoteSet = isQuoteCharacterSet();
        final char quote = quoteSet ? getQuoteCharacter().charValue() : 0;
        final boolean commentMarkerSet = isCommentMarkerSet();
        final char commentChar = commentMarkerSet ? commentMarker.charValue() : 0; // Explicit unboxing is intentional
        final StringBuilder builder = new StringBuilder(IOUtils.DEFAULT_BUFFER_SIZE);
        int c;
        boolean firstChar = true;
        boolean straddling = false;
        final boolean straddleEscapable = isDelimiterStraddleEscapable(delimArray);
        final char[] lookAheadBuffer = new char[delimLength - 1];
        while (EOF != (c = bufferedReader.read())) {
            builder.append((char) c);
            final int lookAheadCount = Math.max(0, bufferedReader.peek(lookAheadBuffer));
            // Match the delimiter against the current character plus the look-ahead buffer only. Rebuilding the test
            // string from the whole accumulated builder made this loop O(n^2) for values without escapable characters.
            final String test = String.valueOf((char) c) + new String(lookAheadBuffer, 0, lookAheadCount);
            final boolean isDelimiterStart = isDelimiter((char) c, test, 0, delimArray, delimLength);
            final boolean isCr = c == Constants.CR;
            final boolean isLf = c == Constants.LF;
            // A leading comment marker would be read back as a comment, so escape it.
            final boolean isComment = commentMarkerSet && firstChar && c == commentChar;
            firstChar = false;
            // Once the remaining stream is a straddling prefix of the delimiter, every remaining character must be
            // escaped: appended after the bare prefix, the delimiter would match one character early on read and
            // shift the field boundary. Such a prefix can only start once the end of the stream is within look-ahead
            // range, so a short peek is a precondition. This mirrors the straddle handling in the CharSequence
            // overload of printWithEscapes.
            if (!straddling && straddleEscapable && lookAheadCount < delimLength - 1 && indexOfDelimiterPrefix(test, delimArray, delimLength) == 0) {
                straddling = true;
            }
            if (isCr || isLf || c == escape || quoteSet && c == quote || isDelimiterStart || isComment || straddling) {
                // write out segment up until this char
                if (pos > start) {
                    append(builder.substring(start, pos), appendable);
                    builder.setLength(0);
                    pos = -1;
                }
                if (isLf) {
                    c = 'n';
                } else if (isCr) {
                    c = 'r';
                }
                escape((char) c, appendable);
                if (isDelimiterStart) {
                    for (int i = 1; i < delimLength; i++) {
                        escape((char) bufferedReader.read(), appendable);
                    }
                }
                start = pos + 1; // start on the current char after this one
            }
            pos++;
        }
        // write last segment
        if (pos > start) {
            appendable.append(builder, start, pos);
        }
    }

    /**
     * Prints a value according to the quote policy, with a quote character required to be set.
     *
     * @param object The original value, used to distinguish numbers from other objects.
     * @param charSeq The character sequence to print.
     * @param out The output.
     * @throws IOException If an I/O error occurs.
     */
    private void printWithQuotes(final Object object, final CharSequence charSeq, final Appendable out) throws IOException {
        boolean quote = false;
        int start = 0;
        int pos = 0;
        final int len = charSeq.length();
        final char[] delim = delimiterChars;
        final int delimLength = delim.length;
        final char quoteChar = getQuoteCharacter().charValue(); // Explicit unboxing is intentional
        // If escape char not specified, default to the quote char
        // This avoids having to keep checking whether there is an escape character
        // at the cost of checking against quote twice
        final char escapeChar = isEscapeCharacterSet() ? getEscapeChar() : quoteChar;
        QuoteMode quoteModePolicy = getQuoteMode();
        if (quoteModePolicy == null) {
            quoteModePolicy = QuoteMode.MINIMAL;
        }
        switch (quoteModePolicy) {
        case ALL:
        case ALL_NON_NULL:
            quote = true;
            break;
        case NON_NUMERIC:
            quote = !(object instanceof Number);
            break;
        case NONE:
            // Use the existing escaping code
            printWithEscapes(charSeq, out);
            return;
        case MINIMAL:
            if (len > 0) {
                char c = charSeq.charAt(pos);
                if (c <= Constants.COMMENT || Character.isWhitespace(c) || isCommentMarkerSet() && c == commentMarker.charValue()) {
                    // Some other chars at the start of a value caused the parser to fail, so for now
                    // encapsulate if we start in anything less than '#'. We are being conservative
                    // by including the default comment char and any configured comment marker too,
                    // which the parser would otherwise read back as a comment line. A leading Unicode
                    // whitespace above ' ' is stripped by ignoreSurroundingSpaces on read, so quote it too.
                    quote = true;
                } else {
                    while (pos < len) {
                        c = charSeq.charAt(pos);
                        if (c == Constants.LF || c == Constants.CR || c == quoteChar || c == escapeChar || isDelimiter(c, charSeq, pos, delim, delimLength)) {
                            quote = true;
                            break;
                        }
                        pos++;
                    }

                    if (!quote) {
                        pos = len - 1;
                        c = charSeq.charAt(pos);
                        // Some other chars at the end caused the parser to fail, so for now
                        // encapsulate if we end in anything less than ' '. A trailing Unicode whitespace
                        // above ' ' is stripped by ignoreSurroundingSpaces on read, so quote it too.
                        if (isTrimChar(c) || Character.isWhitespace(c) || endsWithDelimiterPrefix(charSeq, delim, delimLength)) {
                            quote = true;
                        }
                    }
                }
            }
            if (!quote) {
                // No encapsulation needed - write out the original value
                out.append(charSeq, start, len);
                return;
            }
            break;
        default:
            throw new IllegalStateException("Unexpected Quote value: " + quoteModePolicy);
        }
        if (!quote) {
            // No encapsulation needed - write out the original value
            out.append(charSeq, start, len);
            return;
        }
        // We hit something that needed encapsulation
        out.append(quoteChar);
        // Pick up where we left off: pos should be positioned on the first character that caused
        // the need for encapsulation.
        while (pos < len) {
            final char c = charSeq.charAt(pos);
            if (c == quoteChar || c == escapeChar) {
                // write out the chunk up until this point
                out.append(charSeq, start, pos);
                out.append(escapeChar); // now output the escape
                start = pos; // and restart with the matched char
            }
            pos++;
        }
        // Write the last segment
        out.append(charSeq, start, pos);
        out.append(quoteChar);
    }

    /**
     * Always use quotes unless QuoteMode is NONE, so we do not have to look ahead.
     *
     * @param reader     What to print.
     * @param appendable Where to print it.
     * @throws IOException If an I/O error occurs.
     */
    private void printWithQuotes(final Reader reader, final Appendable appendable) throws IOException {
        if (getQuoteMode() == QuoteMode.NONE) {
            printWithEscapes(reader, appendable);
            return;
        }
        final char quote = getQuoteCharacter().charValue(); // Explicit unboxing is intentional
        final char escape = isEscapeCharacterSet() ? getEscapeChar() : quote;
        // (1) Append opening quote
        append(quote, appendable);
        // (2) Append Reader contents, doubling quotes and escape characters
        int c;
        while (EOF != (c = reader.read())) {
            append((char) c, appendable);
            if (c == quote || c == escape) {
                append((char) c, appendable);
            }
        }
        // (3) Append closing quote
        append(quote, appendable);
    }

    /**
     * Reads the object from the stream and reinitializes transient fields.
     *
     * @param in the input stream.
     * @throws ClassNotFoundException if the class of a serialized object could not be found.
     * @throws IOException            if an I/O error occurs.
     * @throws NotActiveException     if the stream is not currently reading objects.
     */
    private void readObject(final ObjectInputStream in) throws IOException, ClassNotFoundException {
        in.defaultReadObject();
        writeLock = new Object();
        // The constructor validates these invariants, but deserialization bypasses it, so a crafted stream
        // could yield a format the Builder rejects (for example the quote char equal to the delimiter, or
        // QuoteMode.NONE with no escape char) that then misparses or throws in a print/parse callee.
        try {
            validate();
        } catch (final IllegalArgumentException e) {
            throw (InvalidObjectException) new InvalidObjectException(e.getMessage()).initCause(e);
        }
        delimiterChars = delimiter.toCharArray();
    }

    @Override
    public String toString() {
        final StringBuilder sb = new StringBuilder();
        sb.append("Delimiter=<").append(delimiter).append('>');
        if (isEscapeCharacterSet()) {
            sb.append(Constants.SP);
            sb.append("Escape=<").append(escapeCharacter).append('>');
        }
        if (isQuoteCharacterSet()) {
            sb.append(Constants.SP);
            sb.append("QuoteChar=<").append(quoteCharacter).append('>');
        }
        if (quoteMode != null) {
            sb.append(Constants.SP);
            sb.append("QuoteMode=<").append(quoteMode).append('>');
        }
        if (isCommentMarkerSet()) {
            sb.append(Constants.SP);
            sb.append("CommentStart=<").append(commentMarker).append('>');
        }
        if (isNullStringSet()) {
            sb.append(Constants.SP);
            sb.append("NullString=<").append(nullString).append('>');
        }
        if (recordSeparator != null) {
            sb.append(Constants.SP);
            sb.append("RecordSeparator=<").append(recordSeparator).append('>');
        }
        if (getIgnoreEmptyLines()) {
            sb.append(" EmptyLines:ignored");
        }
        if (getIgnoreSurroundingSpaces()) {
            sb.append(" SurroundingSpaces:ignored");
        }
        if (getIgnoreHeaderCase()) {
            sb.append(" IgnoreHeaderCase:ignored");
        }
        sb.append(" SkipHeaderRecord:").append(skipHeaderRecord);
        if (headerComments != null) {
            sb.append(Constants.SP);
            sb.append("HeaderComments:").append(Arrays.toString(headerComments));
        }
        if (headers != null) {
            sb.append(Constants.SP);
            sb.append("Header:").append(Arrays.toString(headers));
        }
        return sb.toString();
    }

    /**
     * Trims a string if trimming is enabled.
     *
     * @param value The string to process.
     * @return The trimmed string if trimming is enabled, otherwise the original string.
     */
    String trim(final String value) {
        return getTrim() ? value.trim() : value;
    }

    /**
     * Tests whether a positive row limit is configured.
     *
     * @return Whether the row limit is greater than zero.
     */
    boolean useMaxRows() {
        return getMaxRows() > 0;
    }

    /**
     * Tests whether a row is within the configured limit.
     *
     * @param rowNum The one-based row number, excluding the header.
     * @return Whether no limit is configured or the row number is at most the limit.
     */
    boolean useRow(final long rowNum) {
        return !useMaxRows() || rowNum <= getMaxRows();
    }

    /**
     * Verifies the validity and consistency of the attributes, and throws an {@link IllegalArgumentException} if necessary.
     *
     * <p>
     * Because an instance can be used for both writing and parsing, not all conditions can be tested here. For example, allowMissingColumnNames is only used
     * for parsing, so it cannot be used here.
     * </p>
     *
     * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
     */
    private void validate() throws IllegalArgumentException {
        if (quoteCharacter != null && contains(delimiter, quoteCharacter.charValue())) { // Explicit unboxing is intentional
            throw new IllegalArgumentException("The quoteChar character and the delimiter cannot be the same ('" + quoteCharacter + "')");
        }
        if (escapeCharacter != null && contains(delimiter, escapeCharacter.charValue())) { // Explicit unboxing is intentional
            throw new IllegalArgumentException("The escape character and the delimiter cannot be the same ('" + escapeCharacter + "')");
        }
        if (commentMarker != null && contains(delimiter, commentMarker.charValue())) { // Explicit unboxing is intentional
            throw new IllegalArgumentException("The comment start character and the delimiter cannot be the same ('" + commentMarker + "')");
        }
        if (quoteCharacter != null && quoteCharacter.equals(commentMarker)) {
            throw new IllegalArgumentException("The comment start character and the quoteChar cannot be the same ('" + commentMarker + "')");
        }
        if (escapeCharacter != null && escapeCharacter.equals(commentMarker)) {
            throw new IllegalArgumentException("The comment start and the escape character cannot be the same ('" + commentMarker + "')");
        }
        if (escapeCharacter == null && quoteMode == QuoteMode.NONE) {
            throw new IllegalArgumentException("Quote mode set to NONE but no escape character is set");
        }
        // Validate headers
        if (headers != null && duplicateHeaderMode != DuplicateHeaderMode.ALLOW_ALL) {
            final Set<String> dupCheckSet = new HashSet<>(headers.length);
            final boolean emptyDuplicatesAllowed = duplicateHeaderMode == DuplicateHeaderMode.ALLOW_EMPTY;
            for (final String header : headers) {
                final boolean blank = isBlank(header);
                // Sanitize all empty headers to the empty string "" when checking duplicates
                final boolean containsHeader = !dupCheckSet.add(blank ? "" : header);
                if (containsHeader && !(blank && emptyDuplicatesAllowed)) {
                    throw new IllegalArgumentException(String.format(
                            "The header contains a duplicate name: \"%s\" in %s. If this is valid then use CSVFormat.Builder.setDuplicateHeaderMode().", header,
                            Arrays.toString(headers)));
                }
            }
        }
    }

    /**
     * Builds a new {@code CSVFormat} that allows duplicate header names.
     *
     * @return A new {@code CSVFormat} that allows duplicate header names.
     * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
     * @since 1.7
     * @deprecated Use {@link Builder#setDuplicateHeaderMode(DuplicateHeaderMode)} with {@link DuplicateHeaderMode#ALLOW_ALL}.
     */
    @Deprecated
    public CSVFormat withAllowDuplicateHeaderNames() {
        return builder().setDuplicateHeaderMode(DuplicateHeaderMode.ALLOW_ALL).get();
    }

    /**
     * Builds a new {@code CSVFormat} with the specified duplicate header names behavior.
     *
     * <p>
     * A value of {@code true} selects {@link DuplicateHeaderMode#ALLOW_ALL}; {@code false} selects
     * {@link DuplicateHeaderMode#ALLOW_EMPTY}, which still permits duplicate null, empty, or blank names.
     * Allowing missing names while parsing is controlled separately by {@link Builder#setAllowMissingColumnNames(boolean)}.
     * </p>
     *
     * @param allowDuplicateHeaderNames {@code true} to allow all duplicates, {@code false} to allow only duplicate missing names.
     * @return A new {@code CSVFormat} with the specified duplicate header names behavior.
     * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
     * @since 1.7
     * @deprecated Use {@link Builder#setDuplicateHeaderMode(DuplicateHeaderMode)} with {@link DuplicateHeaderMode#ALLOW_ALL} or
     *             {@link DuplicateHeaderMode#ALLOW_EMPTY}, respectively.
     */
    @Deprecated
    public CSVFormat withAllowDuplicateHeaderNames(final boolean allowDuplicateHeaderNames) {
        final DuplicateHeaderMode mode = allowDuplicateHeaderNames ? DuplicateHeaderMode.ALLOW_ALL : DuplicateHeaderMode.ALLOW_EMPTY;
        return builder().setDuplicateHeaderMode(mode).get();
    }

    /**
     * Builds a new {@code CSVFormat} with the missing column names behavior of the format set to {@code true}.
     *
     * @return A new CSVFormat that is equal to this but with the specified missing column names behavior.
     * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
     * @since 1.1
     * @see Builder#setAllowMissingColumnNames(boolean)
     * @deprecated Use {@link Builder#setAllowMissingColumnNames(boolean) setAllowMissingColumnNames(true)}.
     */
    @Deprecated
    public CSVFormat withAllowMissingColumnNames() {
        return builder().setAllowMissingColumnNames(true).get();
    }

    /**
     * Builds a new {@code CSVFormat} with the missing column names behavior of the format set to the given value.
     *
     * @param allowMissingColumnNames The missing column names behavior, {@code true} to allow missing column names in the header line, {@code false} to cause
     *                                an {@link IllegalArgumentException} to be thrown.
     * @return A new CSVFormat that is equal to this but with the specified missing column names behavior.
     * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
     * @deprecated Use {@link Builder#setAllowMissingColumnNames(boolean)}.
     */
    @Deprecated
    public CSVFormat withAllowMissingColumnNames(final boolean allowMissingColumnNames) {
        return builder().setAllowMissingColumnNames(allowMissingColumnNames).get();
    }

    /**
     * Builds a new {@code CSVFormat} with whether to flush on close.
     *
     * @param autoFlush whether to flush on close.
     * @return A new CSVFormat that is equal to this but with the specified autoFlush setting.
     * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
     * @since 1.6
     * @deprecated Use {@link Builder#setAutoFlush(boolean)}.
     */
    @Deprecated
    public CSVFormat withAutoFlush(final boolean autoFlush) {
        return builder().setAutoFlush(autoFlush).get();
    }

    /**
     * Builds a new {@code CSVFormat} with the comment start marker of the format set to the specified character. Note that the comment start character is only
     * recognized at the start of a line.
     *
     * @param commentMarker The comment start marker.
     * @return A new CSVFormat that is equal to this one but with the specified character as the comment start marker.
     * @throws IllegalArgumentException thrown if the specified character is a line break, or when any attribute is invalid or inconsistent with other
     *                                  attributes.
     * @deprecated Use {@link Builder#setCommentMarker(char)}.
     */
    @Deprecated
    public CSVFormat withCommentMarker(final char commentMarker) {
        return builder().setCommentMarker(commentMarker).get();
    }

    /**
     * Builds a new {@code CSVFormat} with the comment start marker of the format set to the specified character. Note that the comment start character is only
     * recognized at the start of a line.
     *
     * @param commentMarker The comment start marker, use {@code null} to disable.
     * @return A new CSVFormat that is equal to this one but with the specified character as the comment start marker.
     * @throws IllegalArgumentException thrown if the specified character is a line break, or when any attribute is invalid or inconsistent with other
     *                                  attributes.
     * @deprecated Use {@link Builder#setCommentMarker(Character)}.
     */
    @Deprecated
    public CSVFormat withCommentMarker(final Character commentMarker) {
        return builder().setCommentMarker(commentMarker).get();
    }

    /**
     * Builds a new {@code CSVFormat} with the delimiter of the format set to the specified character.
     *
     * @param delimiter The delimiter character.
     * @return A new CSVFormat that is equal to this with the specified character as a delimiter.
     * @throws IllegalArgumentException thrown if the specified character is a line break, or when any attribute is invalid or inconsistent with other
     *                                  attributes.
     * @deprecated Use {@link Builder#setDelimiter(char)}.
     */
    @Deprecated
    public CSVFormat withDelimiter(final char delimiter) {
        return builder().setDelimiter(delimiter).get();
    }

    /**
     * Builds a new {@code CSVFormat} with the escape character of the format set to the specified character.
     *
     * @param escape The escape character.
     * @return A new CSVFormat that is equal to this but with the specified character as the escape character.
     * @throws IllegalArgumentException thrown if the specified character is a line break, or when any attribute is invalid or inconsistent with other
     *                                  attributes.
     * @deprecated Use {@link Builder#setEscape(char)}.
     */
    @Deprecated
    public CSVFormat withEscape(final char escape) {
        return builder().setEscape(escape).get();
    }

    /**
     * Builds a new {@code CSVFormat} with the escape character of the format set to the specified character.
     *
     * @param escape The escape character, use {@code null} to disable.
     * @return A new CSVFormat that is equal to this but with the specified character as the escape character.
     * @throws IllegalArgumentException thrown if the specified character is a line break, or when any attribute is invalid or inconsistent with other
     *                                  attributes.
     * @deprecated Use {@link Builder#setEscape(Character)}.
     */
    @Deprecated
    public CSVFormat withEscape(final Character escape) {
        return builder().setEscape(escape).get();
    }

    // @formatter:off
    /**
     * Builds a new {@code CSVFormat} using the first record as header.
     *
     * <p>
     * Calling this method is equivalent to calling:
     * </p>
     *
     * <pre>
     * CSVFormat format = aFormat.builder()
     *                           .setHeader()
     *                           .setSkipHeaderRecord(true)
     *                           .get();
     * </pre>
     *
     * <p>
     * Any previously set headers are reset to empty. The resulting format will have {@code skipHeaderRecord = true}.
     * </p>
     *
     * @return A new CSVFormat that is equal to this but using the first record as header.
     * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
     * @since 1.3
     * @see Builder#setSkipHeaderRecord(boolean)
     * @see Builder#setHeader(String...)
     * @deprecated Use {@link Builder#setHeader(String...) setHeader()}.{@link Builder#setSkipHeaderRecord(boolean) setSkipHeaderRecord(true)}.
     */
    // @formatter:on
    @Deprecated
    public CSVFormat withFirstRecordAsHeader() {
        // @formatter:off
        return builder()
                .setHeader()
                .setSkipHeaderRecord(true)
                .get();
        // @formatter:on
    }

    /**
     * Builds a new {@code CSVFormat} with the header of the format defined by the enum class.
     *
     * <p>
     * Example:
     * </p>
     *
     * <pre>
     * public enum MyHeader {
     *     Name, Email, Phone
     * }
     * ...
     * CSVFormat format = aFormat.builder().setHeader(MyHeader.class).get();
     * </pre>
     *
     * <p>
     * The header is also used by the {@link CSVPrinter}.
     * </p>
     *
     * @param headerEnum The enum defining the header, {@code null} to disable the header, or an enum with no constants to read the header from the input.
     * @return A new CSVFormat that is equal to this but with the specified header.
     * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
     * @since 1.3
     * @see Builder#setHeader(String...)
     * @see Builder#setSkipHeaderRecord(boolean)
     * @deprecated Use {@link Builder#setHeader(Class)}.
     */
    @Deprecated
    public CSVFormat withHeader(final Class<? extends Enum<?>> headerEnum) {
        return builder().setHeader(headerEnum).get();
    }

    /**
     * Builds a new {@code CSVFormat} with the header of the format set from the result set metadata. The header can either be parsed automatically from the
     * input file with:
     *
     * <pre>
     * CSVFormat format = aFormat.builder().setHeader().get();
     * </pre>
     *
     * or specified manually with:
     *
     * <pre>
     * CSVFormat format = aFormat.builder().setHeader(resultSet).get();
     * </pre>
     *
     * <p>
     * The header is also used by the {@link CSVPrinter}.
     * </p>
     *
     * @param resultSet The result set whose column labels define the header, or {@code null} to disable the header.
     * @return A new CSVFormat that is equal to this but with the specified header.
     * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
     * @throws SQLException if a database access error occurs or this method is called on a closed result set.
     * @since 1.1
     * @deprecated Use {@link Builder#setHeader(ResultSet)}.
     */
    @Deprecated
    public CSVFormat withHeader(final ResultSet resultSet) throws SQLException {
        return builder().setHeader(resultSet).get();
    }

    /**
     * Builds a new {@code CSVFormat} with the header of the format set from the result set metadata. The header can either be parsed automatically from the
     * input file with:
     *
     * <pre>
     * CSVFormat format = aFormat.builder().setHeader().get();
     * </pre>
     *
     * or specified manually with:
     *
     * <pre>
     * CSVFormat format = aFormat.builder().setHeader(resultSetMetaData).get();
     * </pre>
     *
     * <p>
     * The header is also used by the {@link CSVPrinter}.
     * </p>
     *
     * @param resultSetMetaData The metadata whose column labels define the header, or {@code null} to disable the header.
     * @return A new CSVFormat that is equal to this but with the specified header.
     * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
     * @throws SQLException if a database access error occurs or this method is called on a closed result set.
     * @since 1.1
     * @deprecated Use {@link Builder#setHeader(ResultSetMetaData)}.
     */
    @Deprecated
    public CSVFormat withHeader(final ResultSetMetaData resultSetMetaData) throws SQLException {
        return builder().setHeader(resultSetMetaData).get();
    }

    /**
     * Builds a new {@code CSVFormat} with the header of the format set to the given values. The header can either be parsed automatically from the input file
     * with:
     *
     * <pre>
     * CSVFormat format = aFormat.builder().setHeader().get();
     * </pre>
     *
     * or specified manually with:
     *
     * <pre>
     * CSVFormat format = aFormat.builder().setHeader("name", "email", "phone").get();
     * </pre>
     *
     * <p>
     * The header is also used by the {@link CSVPrinter}.
     * </p>
     *
     * @param header The header, {@code null} if disabled, empty if parsed automatically, user-specified otherwise.
     * @return A new CSVFormat that is equal to this but with the specified header.
     * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
     * @see Builder#setSkipHeaderRecord(boolean)
     * @deprecated Use {@link Builder#setHeader(String...)}.
     */
    @Deprecated
    public CSVFormat withHeader(final String... header) {
        return builder().setHeader(header).get();
    }

    /**
     * Builds a new {@code CSVFormat} with the header comments of the format set to the given values. The comments will be printed first, before the headers.
     * This setting is ignored by the parser.
     *
     * <pre>
     * CSVFormat format = aFormat.builder().setHeaderComments("Generated by Apache Commons CSV.", Instant.now()).get();
     * </pre>
     *
     * @param headerComments The headerComments which will be printed by the Printer before the actual CSV data.
     * @return A new CSVFormat that is equal to this but with the specified header comments.
     * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
     * @since 1.1
     * @see Builder#setSkipHeaderRecord(boolean)
     * @deprecated Use {@link Builder#setHeaderComments(Object...)}.
     */
    @Deprecated
    public CSVFormat withHeaderComments(final Object... headerComments) {
        return builder().setHeaderComments(headerComments).get();
    }

    /**
     * Builds a new {@code CSVFormat} with the empty line skipping behavior of the format set to {@code true}.
     *
     * @return A new CSVFormat that is equal to this but with the specified empty line skipping behavior.
     * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
     * @since 1.1
     * @see Builder#setIgnoreEmptyLines(boolean)
     * @deprecated Use {@link Builder#setIgnoreEmptyLines(boolean) setIgnoreEmptyLines(true)}.
     */
    @Deprecated
    public CSVFormat withIgnoreEmptyLines() {
        return builder().setIgnoreEmptyLines(true).get();
    }

    /**
     * Builds a new {@code CSVFormat} with the empty line skipping behavior of the format set to the given value.
     *
     * @param ignoreEmptyLines The empty line skipping behavior, {@code true} to ignore the empty lines between the records, {@code false} to translate empty
     *                         lines to empty records.
     * @return A new CSVFormat that is equal to this but with the specified empty line skipping behavior.
     * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
     * @deprecated Use {@link Builder#setIgnoreEmptyLines(boolean)}.
     */
    @Deprecated
    public CSVFormat withIgnoreEmptyLines(final boolean ignoreEmptyLines) {
        return builder().setIgnoreEmptyLines(ignoreEmptyLines).get();
    }

    /**
     * Builds a new {@code CSVFormat} with the header ignore case behavior set to {@code true}.
     *
     * @return A new CSVFormat that ignores case when looking up header names.
     * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
     * @since 1.3
     * @see Builder#setIgnoreHeaderCase(boolean)
     * @deprecated Use {@link Builder#setIgnoreHeaderCase(boolean) setIgnoreHeaderCase(true)}.
     */
    @Deprecated
    public CSVFormat withIgnoreHeaderCase() {
        return builder().setIgnoreHeaderCase(true).get();
    }

    /**
     * Builds a new {@code CSVFormat} with whether header names should be accessed ignoring case.
     *
     * @param ignoreHeaderCase Whether header names are matched ignoring case.
     * @return A new CSVFormat that will ignore case header name if specified as {@code true}.
     * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
     * @since 1.3
     * @deprecated Use {@link Builder#setIgnoreHeaderCase(boolean)}.
     */
    @Deprecated
    public CSVFormat withIgnoreHeaderCase(final boolean ignoreHeaderCase) {
        return builder().setIgnoreHeaderCase(ignoreHeaderCase).get();
    }

    /**
     * Builds a new {@code CSVFormat} with the parser trimming behavior of the format set to {@code true}.
     *
     * @return A new CSVFormat that is equal to this but with the specified parser trimming behavior.
     * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
     * @since 1.1
     * @see Builder#setIgnoreSurroundingSpaces(boolean)
     * @deprecated Use {@link Builder#setIgnoreSurroundingSpaces(boolean) setIgnoreSurroundingSpaces(true)}.
     */
    @Deprecated
    public CSVFormat withIgnoreSurroundingSpaces() {
        return builder().setIgnoreSurroundingSpaces(true).get();
    }

    /**
     * Builds a new {@code CSVFormat} with the parser trimming behavior of the format set to the given value.
     *
     * @param ignoreSurroundingSpaces The parser trimming behavior, {@code true} to remove the surrounding spaces, {@code false} to leave the spaces as is.
     * @return A new CSVFormat that is equal to this but with the specified trimming behavior.
     * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
     * @deprecated Use {@link Builder#setIgnoreSurroundingSpaces(boolean)}.
     */
    @Deprecated
    public CSVFormat withIgnoreSurroundingSpaces(final boolean ignoreSurroundingSpaces) {
        return builder().setIgnoreSurroundingSpaces(ignoreSurroundingSpaces).get();
    }

    /**
     * Builds a new {@code CSVFormat} with the specified null string.
     *
     * <p>
     * See {@link #getNullString()} for the conversion rules, including how quoting and escaping affect parsing. Leaving the null string unset does not disable
     * the conversion of unquoted empty fields to {@code null} with {@link QuoteMode#ALL_NON_NULL} or {@link QuoteMode#NON_NUMERIC}.
     * </p>
     *
     * @param nullString The null string, or {@code null} to leave the null string unset.
     * @return A new CSVFormat with the specified null string.
     * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
     * @deprecated Use {@link Builder#setNullString(String)}.
     */
    @Deprecated
    public CSVFormat withNullString(final String nullString) {
        return builder().setNullString(nullString).get();
    }

    /**
     * Builds a new {@code CSVFormat} with the quoteChar of the format set to the specified character.
     *
     * @param quoteChar The quote character.
     * @return A new CSVFormat that is equal to this but with the specified character as quoteChar.
     * @throws IllegalArgumentException thrown if the specified character is a line break, or any attribute is invalid or inconsistent with other attributes.
     * @deprecated Use {@link Builder#setQuote(char)}.
     */
    @Deprecated
    public CSVFormat withQuote(final char quoteChar) {
        return builder().setQuote(quoteChar).get();
    }

    /**
     * Builds a new {@code CSVFormat} with the quoteChar of the format set to the specified character.
     *
     * @param quoteChar The quote character, use {@code null} to disable.
     * @return A new CSVFormat that is equal to this but with the specified character as quoteChar.
     * @throws IllegalArgumentException thrown if the specified character is a line break, or any attribute is invalid or inconsistent with other attributes.
     * @deprecated Use {@link Builder#setQuote(Character)}.
     */
    @Deprecated
    public CSVFormat withQuote(final Character quoteChar) {
        return builder().setQuote(quoteChar).get();
    }

    /**
     * Builds a new {@code CSVFormat} with the specified quote policy.
     *
     * <p>
     * This policy also affects null-value parsing with {@link QuoteMode#ALL_NON_NULL} and {@link QuoteMode#NON_NUMERIC}.
     * See {@link CSVFormat#getNullString()} for details.
     * </p>
     *
     * @param quoteMode The quote policy, or {@code null} to use {@link QuoteMode#MINIMAL} for output.
     * @return A new CSVFormat with the specified quote policy.
     * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
     * @deprecated Use {@link Builder#setQuoteMode(QuoteMode)}.
     */
    @Deprecated
    public CSVFormat withQuoteMode(final QuoteMode quoteMode) {
        return builder().setQuoteMode(quoteMode).get();
    }

    /**
     * Builds a new {@code CSVFormat} with the record separator of the format set to the specified character.
     *
     * <p>
     * <strong>Note:</strong> This setting is only used during printing and does not affect parsing. Parsing currently only works for inputs with '\n', '\r' and
     * "\r\n"
     * </p>
     *
     * @param recordSeparator The record separator to use for output.
     * @return A new CSVFormat that is equal to this but with the specified output record separator.
     * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
     * @deprecated Use {@link Builder#setRecordSeparator(char)}.
     */
    @Deprecated
    public CSVFormat withRecordSeparator(final char recordSeparator) {
        return builder().setRecordSeparator(recordSeparator).get();
    }

    /**
     * Builds a new {@code CSVFormat} with the record separator of the format set to the specified String.
     *
     * <p>
     * <strong>Note:</strong> This setting is only used during printing and does not affect parsing. Parsing currently only works for inputs with '\n', '\r' and
     * "\r\n"
     * </p>
     *
     * @param recordSeparator The record separator to use for output.
     * @return A new CSVFormat that is equal to this but with the specified output record separator.
     * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
     * @deprecated Use {@link Builder#setRecordSeparator(String)}.
     */
    @Deprecated
    public CSVFormat withRecordSeparator(final String recordSeparator) {
        return builder().setRecordSeparator(recordSeparator).get();
    }

    /**
     * Builds a new {@code CSVFormat} with skipping the header record set to {@code true}.
     *
     * @return A new CSVFormat that is equal to this but with the specified skipHeaderRecord setting.
     * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
     * @since 1.1
     * @see Builder#setSkipHeaderRecord(boolean)
     * @see Builder#setHeader(String...)
     * @deprecated Use {@link Builder#setSkipHeaderRecord(boolean) setSkipHeaderRecord(true)}.
     */
    @Deprecated
    public CSVFormat withSkipHeaderRecord() {
        return builder().setSkipHeaderRecord(true).get();
    }

    /**
     * Builds a new {@code CSVFormat} with whether to skip the header record.
     *
     * @param skipHeaderRecord whether to skip the header record.
     * @return A new CSVFormat that is equal to this but with the specified skipHeaderRecord setting.
     * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
     * @see Builder#setHeader(String...)
     * @deprecated Use {@link Builder#setSkipHeaderRecord(boolean)}.
     */
    @Deprecated
    public CSVFormat withSkipHeaderRecord(final boolean skipHeaderRecord) {
        return builder().setSkipHeaderRecord(skipHeaderRecord).get();
    }

    /**
     * Builds a new {@code CSVFormat} with the record separator of the format set to the operating system's line separator string, typically CR+LF on Windows
     * and LF on Linux.
     *
     * <p>
     * <strong>Note:</strong> This setting is only used during printing and does not affect parsing. Parsing currently only works for inputs with '\n', '\r' and
     * "\r\n"
     * </p>
     *
     * @return A new CSVFormat that is equal to this but with the operating system's line separator string.
     * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
     * @since 1.6
     * @deprecated Use {@link Builder#setRecordSeparator(String) setRecordSeparator(System.lineSeparator())}.
     */
    @Deprecated
    public CSVFormat withSystemRecordSeparator() {
        return builder().setRecordSeparator(System.lineSeparator()).get();
    }

    /**
     * Builds a new {@code CSVFormat} to add a trailing delimiter.
     *
     * @return A new CSVFormat that is equal to this but with the trailing delimiter setting.
     * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
     * @since 1.3
     * @deprecated Use {@link Builder#setTrailingDelimiter(boolean) setTrailingDelimiter(true)}.
     */
    @Deprecated
    public CSVFormat withTrailingDelimiter() {
        return builder().setTrailingDelimiter(true).get();
    }

    /**
     * Builds a new {@code CSVFormat} with whether to add a trailing delimiter.
     *
     * @param trailingDelimiter whether to add a trailing delimiter.
     * @return A new CSVFormat that is equal to this but with the specified trailing delimiter setting.
     * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
     * @since 1.3
     * @deprecated Use {@link Builder#setTrailingDelimiter(boolean)}.
     */
    @Deprecated
    public CSVFormat withTrailingDelimiter(final boolean trailingDelimiter) {
        return builder().setTrailingDelimiter(trailingDelimiter).get();
    }

    /**
     * Builds a new {@code CSVFormat} to trim leading and trailing blanks. See {@link #getTrim()} for details of where this is used.
     *
     * @return A new CSVFormat that is equal to this but with the trim setting on.
     * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
     * @since 1.3
     * @deprecated Use {@link Builder#setTrim(boolean) setTrim(true)}.
     */
    @Deprecated
    public CSVFormat withTrim() {
        return builder().setTrim(true).get();
    }

    /**
     * Builds a new {@code CSVFormat} with whether to trim leading and trailing blanks. See {@link #getTrim()} for details of where this is used.
     *
     * @param trim whether to trim leading and trailing blanks.
     * @return A new CSVFormat that is equal to this but with the specified trim setting.
     * @throws IllegalArgumentException Thrown when any attribute is invalid or inconsistent with other attributes.
     * @since 1.3
     * @deprecated Use {@link Builder#setTrim(boolean)}.
     */
    @Deprecated
    public CSVFormat withTrim(final boolean trim) {
        return builder().setTrim(trim).get();
    }

}
