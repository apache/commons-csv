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
import static org.apache.commons.csv.Constants.UNDEFINED;
import static org.apache.commons.io.IOUtils.EOF;

import java.io.IOException;
import java.io.Reader;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import org.apache.commons.io.IOUtils;
import org.apache.commons.io.input.UnsynchronizedReader;

/**
 * A special buffered reader which supports sophisticated read access.
 * <p>
 * In particular the reader supports a look-ahead option, which allows you to see the next char returned by {@link #read()}. This reader also tracks how many
 * characters have been read with {@link #getPosition()}.
 * </p>
 */
final class ExtendedBufferedReader extends UnsynchronizedReader {

    /**
     * Measures the byte-order mark that {@code encoder} prepends to every {@link CharsetEncoder#encode(CharBuffer)} call. Charsets such as {@code UTF-16} emit
     * a BOM each time, which would otherwise be counted once per character. The BOM is the constant prefix shared by encoding one and two characters.
     *
     * @param encoder The encoder to measure.
     * @return The byte-order mark length in bytes, or 0 when the encoder writes none.
     */
    private static int measureBomLength(final CharsetEncoder encoder) {
        try {
            final int one = encoder.encode(CharBuffer.wrap(new char[] { 'a' })).limit();
            final int two = encoder.encode(CharBuffer.wrap(new char[] { 'a', 'a' })).limit();
            return Math.max(0, 2 * one - two);
        } catch (final CharacterCodingException e) {
            return 0;
        }
    }

    /** Source for the single buffer shared by character reads, lookahead and field scans. */
    private final Reader source;

    /** Unread characters occupy [next, limit). A mark retains characters before next across refills. */
    private char[] buffer = new char[IOUtils.DEFAULT_BUFFER_SIZE];

    /**
     * Index of the next unread character in the buffer.
     */
    private int next;

    /**
     * Index immediately after the last buffered character.
     */
    private int limit;

    /**
     * Buffer index to restore on reset, or {@code -1} if the mark is invalid or unset.
     */
    private int mark = -1;

    /**
     * Read-ahead limit used to decide whether to retain the mark when refilling the buffer.
     */
    private int markLimit;

    /** The last char returned */
    private int lastChar = UNDEFINED;

    /**
     * Last character read at the time of the mark.
     */
    private int lastCharMark = UNDEFINED;

    /** The count of EOLs (CR/LF/CRLF) seen so far */
    private long lineNumber;

    /**
     * Line count saved at the mark.
     */
    private long lineNumberMark;

    /** The position, which is the number of characters read so far */
    private long position;

    /**
     * Character position saved at the mark.
     */
    private long positionMark;

    /** The number of bytes read so far. */
    private long bytesRead;

    /**
     * Byte count saved at the mark.
     */
    private long bytesReadMark;

    /** Counts UTF-8 bytes directly, without allocating encoder buffers for every character. */
    private final boolean utf8;

    /** Encoder for other tracked character sets. */
    private final CharsetEncoder encoder;

    /** Bytes {@link #encoder} emits as a byte-order mark on every {@link CharsetEncoder#encode(CharBuffer)} call (for example {@code UTF-16}). */
    private final int bomLength;

    /** Encoded byte lengths for Latin-1 characters on the encoder path. Zero denotes an uncached length. */
    private final int[] encodedLengths;

    /** Exclusive upper bound for characters with the same encoded width, or zero if the encoder must check each character. */
    private final int fixedWidthLimit;

    /** Number of bytes per character below {@link #fixedWidthLimit}. */
    private final int fixedWidth;

    /**
     * Constructs a new instance using the default buffer size.
     *
     * @param reader The underlying reader.
     */
    ExtendedBufferedReader(final Reader reader) {
        this(reader, null, false);
    }

    /**
     * Constructs a new instance with the specified reader, character set, and byte tracking option.
     *
     * @param reader     The underlying reader.
     * @param charset    The character set for encoding, or {@code null} if not applicable.
     * @param trackBytes {@code true} to enable byte tracking; {@code false} to disable it.
     */
    ExtendedBufferedReader(final Reader reader, final Charset charset, final boolean trackBytes) {
        source = reader;
        utf8 = trackBytes && charset == StandardCharsets.UTF_8;
        encoder = charset != null && trackBytes && !utf8 ? charset.newEncoder() : null;
        bomLength = encoder != null ? measureBomLength(encoder) : 0;
        encodedLengths = encoder == null ? null : new int[256];
        if (utf8 || charset == StandardCharsets.ISO_8859_1) {
            fixedWidthLimit = utf8 ? 0x80 : 0x100;
            fixedWidth = 1;
        } else if (charset == StandardCharsets.UTF_16 || charset == StandardCharsets.UTF_16LE || charset == StandardCharsets.UTF_16BE) {
            // Leave surrogate handling and validation to the character-by-character path.
            fixedWidthLimit = Character.MIN_SURROGATE;
            fixedWidth = 2;
        } else {
            fixedWidthLimit = 0;
            fixedWidth = 0;
        }
    }

    /**
     * Closes the stream.
     *
     * @throws IOException If an I/O error occurs.
     */
    @Override
    public void close() throws IOException {
        if (!isClosed()) {
            lastChar = EOF;
            source.close();
            buffer = null;
            next = limit = 0;
            super.close();
        }
    }

    /**
     * Advances over buffered field text containing no line breaks.
     *
     * @param count Number of buffered characters to consume.
     * @throws CharacterCodingException If a character cannot be encoded.
     */
    void consume(final int count) throws CharacterCodingException {
        if (count <= 0) {
            return;
        }
        final int end = next + count;
        if (utf8 || encoder != null) {
            if (fixedWidthLimit == 0 || !hasFixedWidth(next, end)) {
                while (next < end) {
                    final char current = buffer[next++];
                    bytesRead += getEncodedCharLength(current);
                    lastChar = current;
                    position++;
                }
                return;
            }
            bytesRead += (long) count * fixedWidth;
        }
        next = end;
        position += count;
        lastChar = buffer[end - 1];
    }

    /**
     * Matches a single escaped delimiter without advancing past an encoding error.
     *
     * @param delimiter The character to match.
     * @return Whether the delimiter was consumed.
     * @throws IOException If reading or encoding fails.
     */
    boolean consumeDelimiter(final char delimiter) throws IOException {
        if (next == limit && !fill(1) || buffer[next] != delimiter) {
            return false;
        }
        if (utf8 || encoder != null) {
            bytesRead += getEncodedCharLength(delimiter);
        }
        next++;
        position++;
        lastChar = delimiter;
        return true;
    }

    /**
     * Matches and consumes a delimiter directly in the buffer. Delimiters and escape characters cannot contain line breaks.
     *
     * @param delimiter The delimiter, including any embedded escape characters.
     * @param offset The index of the first character still to be read.
     * @return Whether all remaining characters matched and were consumed.
     * @throws IOException If reading or encoding fails.
     */
    boolean consumeDelimiter(final char[] delimiter, final int offset) throws IOException {
        final int length = delimiter.length - offset;
        if (length == 0) {
            return true;
        }
        if (length > limit - next) {
            fill(length);
            if (length > limit - next) {
                return false;
            }
        }
        for (int i = 0; i < length; i++) {
            if (buffer[next + i] != delimiter[offset + i]) {
                return false;
            }
        }
        // As for a bulk read, finish encoding before advancing the reader.
        if (utf8 || encoder != null) {
            bytesRead += getEncodedCharLength(buffer, next, length);
        }
        next += length;
        position += length;
        lastChar = buffer[next - 1];
        return true;
    }

    /**
     * Counts an unterminated final line once, without counting EOF as a character.
     *
     * @return {@link IOUtils#EOF}.
     */
    private int endOfInput() {
        lineNumber = getLineNumber();
        lastChar = EOF;
        return EOF;
    }

    /**
     * Refills the buffer while retaining both unread characters and any active mark.
     * Only lookahead and bulk reads request more than one character. A short read can already contain a complete record.
     *
     * @param required Number of unread characters requested.
     * @return Whether any characters are available, including a partial match at EOF.
     * @throws IOException If reading fails.
     */
    private boolean fill(final int required) throws IOException {
        if (isClosed()) {
            throw new IOException("Stream closed");
        }
        if (mark >= 0 && next - mark >= markLimit) {
            mark = -1;
        }
        final int start = mark < 0 ? next : mark;
        if (start > 0 && start < limit) {
            System.arraycopy(buffer, start, buffer, 0, limit - start);
        }
        next -= start;
        limit -= start;
        if (mark >= 0) {
            mark = 0;
        }
        while (limit - next < required) {
            if (limit == buffer.length) {
                final int capacity = Math.max(markLimit, Math.addExact(next, required));
                buffer = Arrays.copyOf(buffer, (int) Math.min(capacity, 2L * buffer.length));
            }
            final int count = source.read(buffer, limit, buffer.length - limit);
            if (count == EOF) {
                break;
            }
            limit += count;
        }
        return next < limit;
    }

    /**
     * Gets the current buffer for scanning.
     *
     * @return The live buffer, which the lexer must only read until the next refill.
     */
    char[] getBuffer() {
        return buffer;
    }

    /**
     * Gets the exclusive end of the buffered data.
     *
     * @return The exclusive end index.
     */
    int getBufferLimit() {
        return limit;
    }

    /**
     * Gets the index of the next unread character.
     *
     * @return The current buffer index.
     */
    int getBufferPosition() {
        return next;
    }

    /**
     * Gets the number of bytes read by the reader.
     *
     * @return The number of bytes read by the read.
     */
    long getBytesRead() {
        return this.bytesRead;
    }

    /**
     * Gets the encoded byte count for a range of characters.
     *
     * <p>
     * If the range starts with a low surrogate, the last character read must be its matching high surrogate.
     * </p>
     *
     * @param buf The character buffer.
     * @param offset The index of the first character to count.
     * @param length The number of characters to count.
     * @return The number of bytes to add to the current byte position.
     * @throws CharacterCodingException If a character cannot be encoded.
     */
    private long getEncodedCharLength(final char[] buf, final int offset, final int length) throws CharacterCodingException {
        long len = 0;
        int previous = lastChar;
        for (int i = offset; i < offset + length; i++) {
            len += getEncodedCharLength(previous, buf[i]);
            previous = buf[i];
        }
        return len;
    }

    /**
     * Gets the encoded byte count for the current character using the last character read.
     *
     * <p>
     * A supplementary character consists of a high surrogate (U+D800 to U+DBFF) followed by a low surrogate (U+DC00 to U+DFFF) in UTF-16.
     * The reader counts the bytes for the pair when it reads the low surrogate. In UTF-8, the pair encodes to four bytes.
     * </p>
     *
     * @param current The current UTF-16 code unit.
     * @return The byte count for the character or completed surrogate pair, or zero for a high surrogate.
     * @throws CharacterCodingException If the character cannot be encoded or a low surrogate has no matching high surrogate.
     */
    private int getEncodedCharLength(final int current) throws CharacterCodingException {
        return getEncodedCharLength(lastChar, current);
    }

    /**
     * Gets the number of encoded bytes to count for the current character.
     *
     * <p>
     * A high surrogate contributes no bytes until the following low surrogate completes the pair.
     * </p>
     *
     * @param previous The preceding character, or {@link Constants#UNDEFINED} at the start of the input.
     * @param current The character to count.
     * @return The byte count for the character or completed surrogate pair, or zero for a high surrogate.
     * @throws CharacterCodingException If the character cannot be encoded or a low surrogate has no matching high surrogate.
     */
    private int getEncodedCharLength(final int previous, final int current) throws CharacterCodingException {
        final char cChar = (char) current;
        final char lChar = (char) previous;
        if (!Character.isSurrogate(cChar)) {
            if (utf8) {
                return current < 0x80 ? 1 : current < 0x800 ? 2 : 3;
            }
            if (cChar < encodedLengths.length && encodedLengths[cChar] != 0) {
                return encodedLengths[cChar];
            }
            final int length = encoder.encode(CharBuffer.wrap(new char[] { cChar })).limit() - bomLength;
            if (cChar < encodedLengths.length) {
                encodedLengths[cChar] = length;
            }
            return length;
        }
        if (Character.isHighSurrogate(cChar)) {
            // Move on to the next char (low surrogate)
            return 0;
        }
        if (Character.isSurrogatePair(lChar, cChar)) {
            return utf8 ? 4 : encoder.encode(CharBuffer.wrap(new char[] { lChar, cChar })).limit() - bomLength;
        }
        throw new CharacterCodingException();
    }

    /**
     * Returns the last character that was read as an integer (0 to 65535). This will be the last character returned by any of the read methods. This will not
     * include a character read using the {@link #peek()} method. If no character has been read then this will return {@link Constants#UNDEFINED}. If the end of
     * the stream was reached on the last read then this will return {@link IOUtils#EOF}.
     *
     * @return The last character that was read.
     */
    int getLastChar() {
        return lastChar;
    }

    /**
     * Gets the current line number.
     *
     * @return The current line number.
     */
    long getLineNumber() {
        // Check if we are at EOL or EOF or just starting
        if (lastChar == CR || lastChar == LF || lastChar == UNDEFINED || lastChar == EOF) {
            return lineNumber; // counter is accurate
        }
        return lineNumber + 1; // Allow for counter being incremented only at EOL
    }

    /**
     * Gets the character position in the reader.
     *
     * @return The current position in the reader (counting characters, not bytes since this is a Reader).
     */
    long getPosition() {
        return this.position;
    }

    /**
     * Tests whether a buffered range can be counted using the same byte width for every character.
     *
     * @param start The first buffer index.
     * @param end The exclusive end index.
     * @return Whether all characters have the expected width.
     */
    private boolean hasFixedWidth(final int start, final int end) {
        for (int i = start; i < end; i++) {
            if (buffer[i] >= fixedWidthLimit) {
                return false;
            }
        }
        return true;
    }

    @Override
    public void mark(final int readAheadLimit) throws IOException {
        if (readAheadLimit < 0) {
            throw new IllegalArgumentException("Negative read-ahead limit");
        }
        if (isClosed()) {
            throw new IOException("Stream closed");
        }
        mark = next;
        markLimit = readAheadLimit;
        lineNumberMark = lineNumber;
        lastCharMark = lastChar;
        positionMark = position;
        bytesReadMark = bytesRead;
    }

    @Override
    public boolean markSupported() {
        return true;
    }

    /**
     * Gets the next character without consuming it.
     *
     * @return The next character or {@link IOUtils#EOF}.
     * @throws IOException If reading fails.
     */
    int peek() throws IOException {
        if (next == limit && !fill(1)) {
            return EOF;
        }
        // Preserve encoding errors on lookahead without advancing the byte position.
        if (encoder != null || utf8 && Character.isLowSurrogate(buffer[next])) {
            getEncodedCharLength(buffer[next]);
        }
        return buffer[next];
    }

    /**
     * Fills the lookahead buffer, including when the source supplies only one character per read.
     *
     * @param array The destination for peeked characters.
     * @return The number of characters peeked or {@link IOUtils#EOF}.
     * @throws IOException If reading fails.
     */
    int peek(final char[] array) throws IOException {
        return peek(array, 0, array.length);
    }

    /**
     * Copies buffered characters without consuming them, so an interrupted refill leaves the unread prefix intact.
     *
     * @param array The destination array.
     * @param offset The first destination index.
     * @param length The number of characters requested.
     * @return The number of characters copied or {@link IOUtils#EOF}.
     * @throws IOException If reading fails.
     */
    private int peek(final char[] array, final int offset, final int length) throws IOException {
        if (length == 0) {
            return 0;
        }
        if (length > limit - next && !fill(length)) {
            return EOF;
        }
        final int count = Math.min(length, limit - next);
        System.arraycopy(buffer, next, array, offset, count);
        return count;
    }

    @Override
    public int read() throws IOException {
        if (next == limit && !fill(1)) {
            return endOfInput();
        }
        final int current = buffer[next++];
        if (current == CR || current == LF && lastChar != CR) {
            lineNumber++;
        }
        if (utf8 || encoder != null) {
            this.bytesRead += getEncodedCharLength(current);
        }
        lastChar = current;
        position++;
        return lastChar;
    }

    @Override
    public int read(final char[] buf, final int offset, final int length) throws IOException {
        if (length == 0) {
            return 0;
        }
        IOUtils.checkFromIndexSize(buf, offset, length);
        final int len = peek(buf, offset, length);
        if (len == EOF) {
            return endOfInput();
        }
        if (utf8 || encoder != null) {
            this.bytesRead += getEncodedCharLength(buf, offset, len);
        }
        for (int i = offset; i < offset + len; i++) {
            final char ch = buf[i];
            if (ch == LF) {
                if (CR != (i > offset ? buf[i - 1] : lastChar)) {
                    lineNumber++;
                }
            } else if (ch == CR) {
                lineNumber++;
            }
        }
        lastChar = buf[offset + len - 1];
        next += len;
        position += len;
        return len;
    }

    /**
     * Gets the next line, dropping the line terminator(s). This method should only be called when processing a comment, otherwise, information can be lost.
     * <p>
     * Increments {@link #lineNumber} and updates {@link #position}.
     * </p>
     * <p>
     * Sets {@link #lastChar} to {@code Constants.EOF} at EOF, otherwise the last EOL character.
     * </p>
     *
     * @return The line that was read, or null if reached EOF.
     * @throws IOException If reading fails.
     */
    String readLine() throws IOException {
        if (peek() == EOF) {
            return null;
        }
        final StringBuilder buffer = new StringBuilder();
        while (true) {
            final int current = read();
            if (current == CR) {
                final int next = peek();
                if (next == LF) {
                    read();
                }
            }
            if (current == EOF || current == LF || current == CR) {
                break;
            }
            buffer.append((char) current);
        }
        return buffer.toString();
    }

    @Override
    public boolean ready() throws IOException {
        if (isClosed()) {
            throw new IOException("Stream closed");
        }
        return next < limit || source.ready();
    }

    @Override
    public void reset() throws IOException {
        if (isClosed() || mark < 0) {
            throw new IOException("Invalid mark");
        }
        next = mark;
        lineNumber = lineNumberMark;
        lastChar = lastCharMark;
        position = positionMark;
        bytesRead = bytesReadMark;
    }
}
