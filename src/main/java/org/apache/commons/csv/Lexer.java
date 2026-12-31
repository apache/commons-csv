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

import java.io.Closeable;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;

import org.apache.commons.io.IOUtils;

/**
 * Lexical analyzer.
 */
final class Lexer implements Closeable {

    /**
     * A carriage return as a line separator.
     */
    private static final String CR_STRING = Character.toString(Constants.CR);

    /**
     * A line feed as a line separator.
     */
    private static final String LF_STRING = Character.toString(Constants.LF);

    /** Immutable values for single-character ASCII fields, independent of the parsed input. */
    private static final String[] ASCII_STRINGS = new String[128];

    static {
        for (int i = 0; i < ASCII_STRINGS.length; i++) {
            ASCII_STRINGS[i] = Character.toString((char) i);
        }
    }

    /**
     * The sequence of characters separating fields.
     */
    private final char[] delimiter;

    /** Delimiter text following the first escape, with escapes between the remaining characters. */
    private final char[] escapedDelimiter;

    /**
     * The escape character, or {@link Constants#UNDEFINED} if disabled.
     */
    private final int escape;

    /**
     * The quote character, or {@link Constants#UNDEFINED} if disabled.
     */
    private final int quoteChar;

    /**
     * The comment marker, or {@link Constants#UNDEFINED} if disabled.
     */
    private final int commentStart;

    /**
     * Whether to ignore whitespace around unquoted fields and before opening quotes.
     */
    private final boolean ignoreSurroundingSpaces;

    /**
     * Whether to skip empty input lines.
     */
    private final boolean ignoreEmptyLines;

    /**
     * Whether to accept the end of the input inside a quoted field.
     */
    private final boolean lenientEof;

    /**
     * Whether to retain characters between a closing quote and the end of the field.
     */
    private final boolean trailingData;

    /** Whether the record scan must check for escapes or surrounding whitespace. */
    private final boolean checkFieldOptions;

    /** Reusable indexes of field terminators in a single buffered record. */
    private int[] fieldEnds = new int[16];

    /** The buffered reader. */
    private final ExtendedBufferedReader reader;

    /**
     * The first line separator recognized by the lexer, or {@code null} if none has been seen.
     */
    private String firstEol;

    /**
     * Whether the last field ended with a delimiter, so an immediate end of input implies an empty field.
     */
    private boolean isLastTokenDelimiter;

    /** First escape found by the record scan in the next unconsumed field, or -1. */
    private int pendingEscape = -1;

    /**
     * Creates a lexer for the given input and CSV format.
     *
     * @param format The rules for recognizing fields, records, and comments.
     * @param reader The buffered input to read.
     */
    Lexer(final CSVFormat format, final ExtendedBufferedReader reader) {
        this.reader = reader;
        this.delimiter = format.getDelimiterCharArray();
        this.escape = nullToDisabled(format.getEscapeCharacter());
        this.quoteChar = nullToDisabled(format.getQuoteCharacter());
        this.commentStart = nullToDisabled(format.getCommentMarker());
        this.ignoreSurroundingSpaces = format.getIgnoreSurroundingSpaces();
        this.ignoreEmptyLines = format.getIgnoreEmptyLines();
        this.lenientEof = format.getLenientEof();
        this.trailingData = format.getTrailingData();
        this.checkFieldOptions = escape != Constants.UNDEFINED || ignoreSurroundingSpaces;
        if (delimiter.length == 1 || escape == Constants.UNDEFINED) {
            escapedDelimiter = delimiter;
        } else {
            escapedDelimiter = new char[2 * delimiter.length - 1];
            escapedDelimiter[0] = delimiter[0];
            for (int i = 1; i < delimiter.length; i++) {
                escapedDelimiter[2 * i - 1] = (char) escape;
                escapedDelimiter[2 * i] = delimiter[i];
            }
        }
    }

    /**
     * Appends an ordinary character and the remaining buffered text up to the next special character.
     * The reader handles line breaks separately so it can update the line and character positions.
     *
     * @param token The token being built.
     * @param current The character just read.
     * @param stop The quote character or the first character of the delimiter.
     * @throws IOException If a character cannot be encoded.
     */
    private void appendBufferedText(final Token token, final int current, final int stop) throws IOException {
        token.buffer.append((char) current);
        final char[] buffer = reader.getBuffer();
        final int next = reader.getBufferPosition();
        final int limit = reader.getBufferLimit();
        final int end = findSpecialCharacter(buffer, next, limit, stop);
        if (end > next) {
            token.buffer.append(buffer, next, end - next);
            reader.consume(end - next);
        }
    }

    /**
     * Appends the next escaped character to the token's content.
     *
     * @param token The current token.
     * @throws IOException  on stream access error.
     * @throws CSVException Thrown on invalid input.
     */
    private void appendNextEscapedCharacterToToken(final Token token) throws IOException {
        if (isEscapeDelimiter()) {
            if (delimiter.length == 1) {
                token.buffer.append(delimiter[0]);
            } else {
                token.buffer.append(delimiter);
            }
            token.isEscaped = true;
        } else {
            final int unescaped = readEscape();
            if (unescaped == EOF) { // unexpected char after escape
                // The escape character is kept verbatim, so nothing was translated.
                token.buffer.append((char) escape).append((char) reader.getLastChar());
            } else {
                token.buffer.append((char) unescaped);
                token.isEscaped = true;
            }
        }
    }

    /**
     * Closes resources.
     *
     * @throws IOException
     *             If an I/O error occurs.
     */
    @Override
    public void close() throws IOException {
        reader.close();
    }

    /**
     * Finds the first character that needs delimiter, quote, escape or line break handling.
     *
     * @param buffer The reader buffer.
     * @param start The first character to scan.
     * @param limit The exclusive end of the buffered input.
     * @param stop The quote character or the first character of the delimiter.
     * @return The first stop character, escape or line break index, or {@code limit} if none was found.
     */
    private int findSpecialCharacter(final char[] buffer, final int start, final int limit, final int stop) {
        int end = start;
        while (end < limit) {
            final char c = buffer[end];
            if (c == stop || c == escape || c <= Constants.CR && (c == Constants.CR || c == Constants.LF)) {
                break;
            }
            end++;
        }
        return end;
    }

    /**
     * Finds a field terminator or an escape requiring token parsing. A closing quote must be followed directly by a separator or line break.
     *
     * @param buffer The current reader buffer.
     * @param start The first character to scan, after any opening quote.
     * @param limit The exclusive end of the buffered input.
     * @param quoted Whether the field starts with a quote.
     * @param separator The single-character delimiter.
     * @return The terminator or escape index, {@code limit} if the field text fills the buffer, or -1 if the quote needs further processing.
     */
    private int findTerminator(final char[] buffer, final int start, final int limit, final boolean quoted, final char separator) {
        final int stop = quoted ? quoteChar : separator;
        int end = start;
        if (escape == Constants.UNDEFINED) {
            // Keep the escape comparison out of the common loop.
            while (end < limit) {
                final char c = buffer[end];
                if (c == stop || c <= Constants.CR && (c == Constants.CR || c == Constants.LF)) {
                    break;
                }
                end++;
            }
        } else {
            end = findSpecialCharacter(buffer, start, limit, stop);
        }
        if (quoted && end < limit) {
            // Quotes take precedence when the quote and escape characters are identical.
            if (buffer[end] != quoteChar) {
                return isEscape(buffer[end]) ? end : -1;
            }
            if (end + 1 == limit) {
                return -1;
            }
            final char following = buffer[++end];
            if (following != separator && following != Constants.CR && following != Constants.LF) {
                return -1;
            }
        }
        return end;
    }

    /**
     * Gets the number of bytes read.
     *
     * @return The number of bytes read.
     */
    long getBytesRead() {
        return reader.getBytesRead();
    }

    /**
     * Gets the current character position.
     *
     * @return The current character position.
     */
    long getCharacterPosition() {
        return reader.getPosition();
    }

    /**
     * Gets the current line number.
     *
     * @return The current line number.
     */
    long getCurrentLineNumber() {
        return reader.getLineNumber();
    }

    /**
     * Gets the first line separator recognized by the lexer.
     *
     * @return The line separator, or {@code null} if none has been seen.
     */
    String getFirstEol() {
        return firstEol;
    }

    /**
     * Tests whether the underlying reader is closed.
     *
     * @return {@code true} if the reader is closed.
     */
    boolean isClosed() {
        return reader.isClosed();
    }

    /**
     * Tests whether the character matches the comment marker.
     *
     * @param ch The character to test.
     * @return {@code true} if the character matches the comment marker.
     */
    boolean isCommentStart(final int ch) {
        return ch == commentStart;
    }

    /**
     * Tests whether the current character starts a delimiter and consumes its remaining characters on a match.
     *
     * @param ch
     *             the current character.
     * @return true if the next characters constitute a delimiter.
     * @throws IOException If an I/O error occurs.
     */
    boolean isDelimiter(final int ch) throws IOException {
        isLastTokenDelimiter = false;
        if (ch == delimiter[0]) {
            isLastTokenDelimiter = delimiter.length == 1 || reader.consumeDelimiter(delimiter, 1);
        }
        return isLastTokenDelimiter;
    }

    /**
     * Tests whether the given character occurs in the delimiter.
     *
     * @param ch the character to test.
     * @return true if the given character occurs in the delimiter.
     */
    private boolean isDelimiterChar(final int ch) {
        for (final char delimiterChar : delimiter) {
            if (ch == delimiterChar) {
                return true;
            }
        }
        return false;
    }

    /**
     * Tests if the given character indicates the end of the file.
     *
     * @param ch The character to test.
     * @return true if the given character indicates the end of the file.
     */
    boolean isEndOfFile(final int ch) {
        return ch == EOF;
    }

    /**
     * Tests if the given character is the escape character.
     *
     * @param ch The character to test.
     * @return true if the given character is the escape character.
     */
    boolean isEscape(final int ch) {
        return ch == escape;
    }

    /**
     * Tests for and consumes an escaped delimiter after the initial escape character.
     *
     * <p>
     * For example, if the delimiter is {@code [|]} and the escape character is {@code !}, the escaped delimiter is {@code ![!|!]}.
     * </p>
     *
     * @return true if the next characters constitute an escape delimiter.
     * @throws IOException If an I/O error occurs.
     */
    boolean isEscapeDelimiter() throws IOException {
        return delimiter.length == 1 ? reader.consumeDelimiter(delimiter[0]) : reader.consumeDelimiter(escapedDelimiter, 0);
    }

    /**
     * Tests whether the character is an escape character, quote character, or comment marker.
     *
     * @param ch The character to test.
     * @return {@code true} if the character has one of these roles.
     */
    private boolean isMetaChar(final int ch) {
        return ch == escape || ch == quoteChar || ch == commentStart;
    }

    /**
     * Tests whether the character matches the quote character.
     *
     * @param ch The character to test.
     * @return {@code true} if the character matches the quote character.
     */
    boolean isQuoteChar(final int ch) {
        return ch == quoteChar;
    }

    /**
     * Tests if the current character represents the start of a line: a CR, LF, or is at the start of the file.
     *
     * @param ch The character to check.
     * @return true if the character is at the start of a line.
     */
    boolean isStartOfLine(final int ch) {
        return ch == Constants.LF || ch == Constants.CR || ch == Constants.UNDEFINED;
    }

    /**
     * Returns the next token.
     * <p>
     * A token corresponds to a term, a record change or an end-of-file indicator.
     * </p>
     *
     * @param token An existing Token object to reuse. The caller is responsible for initializing the Token.
     * @return The next token found.
     * @throws IOException  on stream access error.
     * @throws CSVException Thrown on invalid input.
     */
    Token nextToken(final Token token) throws IOException {
        // The record scan leaves the field in this buffer. Its escape index applies only to this token.
        final int escapeIndex = pendingEscape;
        pendingEscape = -1;
        // Get the last read char (required for empty line detection)
        int lastChar = reader.getLastChar();
        // read the next char and set eol
        int c = reader.read();
        // Note: The following call will swallow LF if c == CR. But we don't need to know if the last char was CR or LF - they are equivalent here.
        boolean eol = readEndOfLine(c);
        // empty line detection: eol AND (last char was EOL or beginning)
        if (ignoreEmptyLines) {
            while (eol && isStartOfLine(lastChar)) {
                // Go on char ahead ...
                lastChar = c;
                c = reader.read();
                eol = readEndOfLine(c);
                // reached the end of the file without any content (empty line at the end)
                if (isEndOfFile(c)) {
                    token.type = Token.Type.EOF;
                    // don't set token.isReady here because no content
                    return token;
                }
            }
        }
        // Did we reach EOF during the last iteration already? EOF
        if (isEndOfFile(lastChar) || !isLastTokenDelimiter && isEndOfFile(c)) {
            token.type = Token.Type.EOF;
            // don't set token.isReady here because no content
            return token;
        }
        if (isStartOfLine(lastChar) && isCommentStart(c)) {
            final String line = reader.readLine();
            if (line == null) {
                token.type = Token.Type.EOF;
                // don't set token.isReady here because no content
                return token;
            }
            token.content = line.trim();
            token.type = Token.Type.COMMENT;
            return token;
        }
        // A successful multi-character delimiter check consumes the tail, so only check each character once.
        if (ignoreSurroundingSpaces) {
            while (!eol && Character.isWhitespace((char) c)) {
                if (isDelimiter(c)) {
                    token.type = Token.Type.TOKEN;
                    return token;
                }
                c = reader.read();
                eol = readEndOfLine(c);
            }
        }
        if (isDelimiter(c)) {
            token.content = "";
            token.type = Token.Type.TOKEN;
        } else if (eol) {
            token.content = "";
            token.type = Token.Type.EORECORD;
        } else if (isEndOfFile(c)) {
            token.content = "";
            token.type = Token.Type.EOF;
            token.isReady = true;
        } else if (delimiter.length == 1 && parseBufferedToken(token, c, escapeIndex)) {
            return token;
        } else if (isQuoteChar(c)) {
            return parseEncapsulatedToken(token);
        } else {
            return parseSimpleToken(token, c);
        }
        return token;
    }

    /**
     * Converts an optional character to the integer used by the lexer.
     *
     * @param c The configured character, or {@code null} to disable it.
     * @return The character value, or {@link Constants#UNDEFINED} if disabled.
     */
    private int nullToDisabled(final Character c) {
        return c == null ? Constants.UNDEFINED : c.charValue(); // Explicit unboxing
    }

    /**
     * Scans a field in the current buffer. For a split field, keep the text already scanned and resume parsing at the next buffer.
     * Leave escapes, embedded newlines, doubled quotes and trailing text to the regular parsing loop.
     *
     * @param token The token to fill.
     * @param first The first character, already consumed by {@link #nextToken(Token)}.
     * @param escapeIndex The first escape already located by the record scan, or -1 if none.
     * @return Whether the field and its terminator were consumed.
     * @throws IOException If reading fails.
     */
    private boolean parseBufferedToken(final Token token, final int first, final int escapeIndex) throws IOException {
        final char[] buffer = reader.getBuffer();
        final int next = reader.getBufferPosition();
        final int limit = reader.getBufferLimit();
        final boolean quoted = isQuoteChar(first);
        final char separator = delimiter[0];
        if (!quoted && isEscape(first)) {
            return false;
        }
        final int terminator = escapeIndex >= 0 ? escapeIndex : findTerminator(buffer, next, limit, quoted, separator);
        if (terminator < 0) {
            return false;
        }
        // No lookahead since reading the first character. Include it unless it was the opening quote.
        final int start = quoted ? next : next - 1;
        if (terminator == limit || isEscape(buffer[terminator])) {
            // Resume at the escape or the next buffer, without rescanning the ordinary text.
            if (!quoted && terminator == next) {
                // Only the first character has been read. No buffered range to consume.
                token.buffer.append((char) first);
            } else {
                token.buffer.append(buffer, start, terminator - start);
                reader.consume(terminator - next);
            }
            if (quoted) {
                parseEncapsulatedToken(token);
            } else {
                parseSimpleToken(token, reader.read());
            }
            return true;
        }
        // nextToken has already skipped leading whitespace for unquoted fields.
        int end = quoted ? terminator - 1 : terminator;
        if (!quoted && ignoreSurroundingSpaces) {
            while (end > start && Character.isWhitespace(buffer[end - 1])) {
                end--;
            }
        }
        token.content = start == end ? "" : new String(buffer, start, end - start);
        token.isQuoted = quoted;
        reader.consume(terminator - next);
        final int c = reader.read();
        isLastTokenDelimiter = c == separator;
        if (isLastTokenDelimiter) {
            token.type = Token.Type.TOKEN;
        } else {
            readEndOfLine(c);
            token.type = Token.Type.EORECORD;
        }
        return true;
    }

    /**
     * Parses an encapsulated token.
     * <p>
     * Encapsulated tokens are surrounded by the given encapsulating string. The encapsulator itself might be included
     * in the token using a doubling syntax (as "", '') or using escaping (as in \", \'). After the closing encapsulator,
     * the lexer skips whitespace or retains trailing data if enabled. The token type depends on what ends the field.
     * </p>
     * <ul>
     * <li>{@code TOKEN} for a delimiter.</li>
     * <li>{@code EORECORD} for a line ending.</li>
     * <li>{@code EOF} for the end of the stream. Lenient EOF allows the stream to end before the closing encapsulator.</li>
     * </ul>
     *
     * @param token
     *            the current token
     * @return A valid token object
     * @throws IOException
     *             Thrown when in an invalid state: EOF before closing encapsulator or invalid character before
     *             delimiter or EOL.
     * @throws CSVException Thrown on invalid input.
     */
    private Token parseEncapsulatedToken(final Token token) throws IOException {
        token.isQuoted = true;
        // Save current line number in case needed for IOE
        final long startLineNumber = getCurrentLineNumber();
        int c;
        while (true) {
            c = reader.read();
            if (isQuoteChar(c)) {
                if (isQuoteChar(reader.peek())) {
                    // double or escaped encapsulator -> add single encapsulator to token
                    c = reader.read();
                    token.buffer.append((char) c);
                } else {
                    // token finish mark (encapsulator) reached: ignore whitespace till delimiter
                    while (true) {
                        c = reader.read();
                        if (isDelimiter(c)) {
                            token.type = Token.Type.TOKEN;
                            return token;
                        }
                        if (isEndOfFile(c)) {
                            token.type = Token.Type.EOF;
                            token.isReady = true; // There is data at EOF
                            return token;
                        }
                        if (readEndOfLine(c)) {
                            token.type = Token.Type.EORECORD;
                            return token;
                        }
                        if (trailingData) {
                            token.buffer.append((char) c);
                        } else if (!Character.isWhitespace((char) c)) {
                            // error invalid char between token and next delimiter
                            throw new CSVException("Invalid character between encapsulated token and delimiter at line: %,d, position: %,d",
                                    getCurrentLineNumber(), getCharacterPosition());
                        }
                    }
                }
            } else if (isEscape(c)) {
                appendNextEscapedCharacterToToken(token);
            } else if (isEndOfFile(c)) {
                if (lenientEof) {
                    token.type = Token.Type.EOF;
                    token.isReady = true; // There is data at EOF
                    return token;
                }
                // error condition (end of file before end of token)
                throw new CSVException("(startline %,d) EOF reached before encapsulated token finished", startLineNumber);
            } else {
                appendBufferedText(token, c, quoteChar);
            }
        }
    }

    /**
     * Parses a simple token.
     * <p>
     * Simple tokens are tokens that are not surrounded by encapsulators. A simple token might contain escaped delimiters (as \, or \;). The token is finished
     * when one of the following conditions becomes true:
     * </p>
     * <ul>
     * <li>The end of line has been reached (EORECORD)</li>
     * <li>The end of stream has been reached (EOF)</li>
     * <li>An unescaped delimiter has been reached (TOKEN)</li>
     * </ul>
     *
     * @param token The current token.
     * @param ch     The current character.
     * @return The filled token.
     * @throws IOException  on stream access error.
     * @throws CSVException Thrown on invalid input.
     */
    private Token parseSimpleToken(final Token token, final int ch) throws IOException {
        // Faster to use while(true)+break than while(token.type == INVALID)
        int cur = ch;
        while (true) {
            if (readEndOfLine(cur)) {
                token.type = Token.Type.EORECORD;
                break;
            }
            if (isEndOfFile(cur)) {
                token.type = Token.Type.EOF;
                token.isReady = true; // There is data at EOF
                break;
            }
            if (isDelimiter(cur)) {
                token.type = Token.Type.TOKEN;
                break;
            }
            // continue
            if (isEscape(cur)) {
                appendNextEscapedCharacterToToken(token);
            } else {
                appendBufferedText(token, cur, delimiter[0]);
            }
            cur = reader.read(); // continue
        }

        if (ignoreSurroundingSpaces) {
            trimTrailingSpaces(token.buffer);
        }

        return token;
    }

    /**
     * Reads as many complete fields as possible from the current buffer.
     *
     * <p>
     * A line ending completes the record. Otherwise, this method appends the completed fields to the caller's list and leaves the reader at the first field
     * that needs token parsing. The caller handles trimming and null conversion and must not require the original quoting of each field.
     * </p>
     *
     * @param prefix Receives the completed fields only when the record needs further parsing.
     * @return A new array of field values for a complete record, or null to continue with {@link #nextToken(Token)}.
     * @throws IOException If reading the line ending fails or a character cannot be encoded.
     */
    String[] readBufferedRecord(final List<String> prefix) throws IOException {
        if (delimiter.length != 1) {
            return null;
        }
        final char[] buffer = reader.getBuffer();
        final int limit = reader.getBufferLimit();
        final int next = reader.getBufferPosition();
        if (next == limit || buffer[next] == commentStart || buffer[next] == Constants.CR || buffer[next] == Constants.LF) {
            return null;
        }
        final char separator = delimiter[0];
        int[] ends = fieldEnds;
        int count = 0;
        int escapeIndex = -1;
        int start = next;
        while (start < limit) {
            final boolean quoted = isQuoteChar(buffer[start]);
            final int end = findTerminator(buffer, quoted ? start + 1 : start, limit, quoted, separator);
            if (end < 0 || end == limit) {
                break;
            }
            if (checkFieldOptions) {
                if (ignoreSurroundingSpaces && start < end && (Character.isWhitespace(buffer[start]) || Character.isWhitespace(buffer[end - 1]))) {
                    break;
                }
                if (isEscape(buffer[end])) {
                    // A leading escape is handled by nextToken, which may also skip a whitespace escape.
                    if (end > start) {
                        escapeIndex = end;
                    }
                    break;
                }
            }
            if (count == ends.length) {
                ends = Arrays.copyOf(ends, count * 2);
                fieldEnds = ends;
            }
            ends[count++] = end;
            if (buffer[end] != separator) {
                break;
            }
            start = end + 1;
        }
        if (count == 0) {
            pendingEscape = escapeIndex;
            return null;
        }
        // A delimiter leaves a field to parse, even if the next read reaches EOF.
        final int lastTerminator = ends[count - 1];
        final boolean complete = buffer[lastTerminator] != separator;
        final String[] values = complete ? new String[count] : null;
        int fieldStart = next;
        for (int i = 0; i < count; i++) {
            final int fieldEnd = ends[i];
            final int quoteWidth = isQuoteChar(buffer[fieldStart]) ? 1 : 0;
            final int length = fieldEnd - fieldStart - 2 * quoteWidth;
            final String value;
            if (length == 0) {
                value = "";
            } else if (length == 1 && buffer[fieldStart + quoteWidth] < ASCII_STRINGS.length) {
                value = ASCII_STRINGS[buffer[fieldStart + quoteWidth]];
            } else {
                value = new String(buffer, fieldStart + quoteWidth, length);
            }
            if (values != null) {
                values[i] = value;
            } else {
                prefix.add(value);
            }
            fieldStart = fieldEnd + 1;
        }
        reader.consume(lastTerminator - next);
        final int terminator = reader.read();
        isLastTokenDelimiter = !complete;
        if (complete) {
            readEndOfLine(terminator);
        }
        pendingEscape = escapeIndex;
        return values;
    }

    /**
     * Recognizes CR, LF, and CRLF line endings, consuming the LF after a CR.
     *
     * @param ch The character just read.
     * @return {@code true} if the character is CR or LF.
     * @throws IOException If looking ahead or consuming the LF fails.
     */
    boolean readEndOfLine(final int ch) throws IOException {
        // check if we have \r\n...
        int cur = ch;
        if (cur == Constants.CR && reader.peek() == Constants.LF) {
            // note: does not change ch outside of this method!
            cur = reader.read();
            // Save the EOL state
            if (firstEol == null) {
                this.firstEol = Constants.CRLF;
            }
        }
        // save EOL state here.
        if (firstEol == null) {
            if (cur == Constants.LF) {
                this.firstEol = LF_STRING;
            } else if (cur == Constants.CR) {
                this.firstEol = CR_STRING;
            }
        }

        return cur == Constants.LF || cur == Constants.CR;
    }

    // TODO escape handling needs more work
    /**
     * Handle an escape sequence. The current character must be the escape character. On return, the next character is available by calling
     * {@link ExtendedBufferedReader#getLastChar()} on the input stream.
     *
     * @return The unescaped character (as an int) or {@link IOUtils#EOF} if char following the escape is invalid.
     * @throws IOException  if there is a problem reading the stream or the end of stream is detected: the escape character is not allowed at end of stream
     * @throws CSVException Thrown on invalid input.
     */
    int readEscape() throws IOException {
        // the escape char has just been read (normally a backslash)
        final int ch = reader.read();
        switch (ch) {
        case 'r':
            return Constants.CR;
        case 'n':
            return Constants.LF;
        case 't':
            return Constants.TAB;
        case 'b':
            return Constants.BACKSPACE;
        case 'f':
            return Constants.FF;
        case Constants.CR:
        case Constants.LF:
        case Constants.FF: // TODO is this correct?
        case Constants.TAB: // TODO is this correct? Do tabs need to be escaped?
        case Constants.BACKSPACE: // TODO is this correct?
            return ch;
        case EOF:
            throw new CSVException("EOF while processing escape sequence");
        default:
            // 1) Now check for meta-characters
            // 2) An escaped delimiter character unescapes to the bare character: the printer escapes each character of
            //    a multi-character delimiter individually, including a straddling prefix of the delimiter at the end of
            //    an unquoted value. A fully escaped delimiter never reaches this method: isEscapeDelimiter() consumes it
            //    first.
            if (isMetaChar(ch) || isDelimiterChar(ch)) {
                return ch;
            }
            // indicate unexpected char - available from in.getLastChar()
            return EOF;
        }
    }

    /**
     * Removes trailing whitespace from the buffer in place.
     *
     * @param buffer The field content to trim.
     */
    void trimTrailingSpaces(final StringBuilder buffer) {
        int length = buffer.length();
        while (length > 0 && Character.isWhitespace(buffer.charAt(length - 1))) {
            length--;
        }
        if (length != buffer.length()) {
            buffer.setLength(length);
        }
    }
}
