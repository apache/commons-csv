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

import static org.apache.commons.csv.Constants.UNDEFINED;
import static org.apache.commons.io.IOUtils.EOF;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.StringReader;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Test;

/**
 * Test {@link ExtendedBufferedReader}.
 */
class ExtendedBufferedReaderTest {

    static final String LF = "\n";
    static final String CR = "\r";
    static final String CRLF = CR + LF;
    static final String LFCR = LF + CR; // easier to read the string below

    private ExtendedBufferedReader createBufferedReader(final String s) {
        return new ExtendedBufferedReader(new StringReader(s));
    }

    @Test
    void testClosedReaderDiscardsBufferedData() throws IOException {
        final ExtendedBufferedReader reader = createBufferedReader("ab");
        try (ExtendedBufferedReader input = reader) {
            assertEquals('a', input.read());
            assertTrue(input.ready());
        }
        assertTrue(reader.isClosed());
        assertThrows(IOException.class, reader::read);
        assertThrows(IOException.class, reader::peek);
        assertThrows(IOException.class, reader::ready);
        assertThrows(IOException.class, () -> reader.mark(1));
        assertThrows(IOException.class, reader::reset);
    }

    @Test
    void testConsumeBeyondLatin1Range() throws IOException {
        try (ExtendedBufferedReader reader = new ExtendedBufferedReader(new StringReader("aÿé\u0100x"), StandardCharsets.ISO_8859_1, true)) {
            assertEquals('a', reader.read());
            reader.consume(2);
            assertEquals(3, reader.getBytesRead());
            assertThrows(CharacterCodingException.class, () -> reader.consume(1));
            assertEquals(3, reader.getBytesRead());
            assertEquals(3, reader.getPosition());
            assertEquals('é', reader.getLastChar());
        }
    }

    @Test
    void testConsumeDelimiterAcrossRefills() throws IOException {
        final char[] delimiter = "aé😀".toCharArray();
        try (ExtendedBufferedReader reader = new ExtendedBufferedReader(new ChunkedReader("aé😀aé"), StandardCharsets.UTF_8, true)) {
            assertEquals('a', reader.read());
            reader.mark(6);
            assertFalse(reader.consumeDelimiter("aéX".toCharArray(), 1));
            assertEquals(1, reader.getPosition());
            assertEquals(1, reader.getBytesRead());
            assertTrue(reader.consumeDelimiter(delimiter, 1));
            assertEquals(4, reader.getPosition());
            assertEquals(7, reader.getBytesRead());
            assertFalse(reader.consumeDelimiter(delimiter, 0));
            assertEquals('a', reader.peek());
            reader.reset();
            assertEquals('a', reader.getLastChar());
            assertTrue(reader.consumeDelimiter(delimiter, 1));
            assertEquals(7, reader.getBytesRead());
        }
    }

    @Test
    void testConsumeDelimiterEncodingFailureDoesNotAdvanceReader() throws IOException {
        try (ExtendedBufferedReader reader = new ExtendedBufferedReader(new StringReader("aaé"), StandardCharsets.US_ASCII, true)) {
            assertThrows(CharacterCodingException.class, () -> reader.consumeDelimiter("aaé".toCharArray(), 0));
            assertEquals(0, reader.getPosition());
            assertEquals(0, reader.getBytesRead());
            assertEquals(UNDEFINED, reader.getLastChar());
            assertEquals('a', reader.read());
            assertEquals('a', reader.read());
            assertEquals(2, reader.getBytesRead());
            assertThrows(CharacterCodingException.class, reader::peek);
        }
    }

    @Test
    void testConsumeSingleDelimiter() throws IOException {
        try (ExtendedBufferedReader reader = new ExtendedBufferedReader(new StringReader("é,"), StandardCharsets.UTF_8, true)) {
            assertFalse(reader.consumeDelimiter(','));
            assertTrue(reader.consumeDelimiter('é'));
            assertEquals(2, reader.getBytesRead());
            assertEquals(1, reader.getPosition());
            assertEquals('é', reader.getLastChar());
            assertTrue(reader.consumeDelimiter(','));
            assertFalse(reader.consumeDelimiter(','));
            assertEquals(3, reader.getBytesRead());
        }
        try (ExtendedBufferedReader reader = new ExtendedBufferedReader(new StringReader("é"), StandardCharsets.US_ASCII, true)) {
            assertFalse(reader.consumeDelimiter(','));
            assertThrows(CharacterCodingException.class, () -> reader.consumeDelimiter('é'));
            assertEquals(0, reader.getBytesRead());
            assertEquals(0, reader.getPosition());
            assertThrows(CharacterCodingException.class, reader::read);
        }
    }

    @Test
    void testConsumeUtf16AcrossSurrogates() throws IOException {
        final String text = "aé\uD7FF😀\uE000";
        for (final Charset charset : new Charset[] { StandardCharsets.UTF_16, StandardCharsets.UTF_16BE, StandardCharsets.UTF_16LE }) {
            try (ExtendedBufferedReader reader = new ExtendedBufferedReader(new StringReader(text), charset, true)) {
                assertEquals('a', reader.read());
                reader.consume(2);
                assertEquals(6, reader.getBytesRead());
                reader.consume(1);
                assertEquals(6, reader.getBytesRead());
                reader.consume(2);
                assertEquals(12, reader.getBytesRead());
                assertEquals(text.length(), reader.getPosition());
                assertEquals('\uE000', reader.getLastChar());
            }
        }
    }

    @Test
    void testEmptyInput() throws Exception {
        try (ExtendedBufferedReader br = createBufferedReader("")) {
            assertEquals(0, br.getLineNumber());
            assertEquals(EOF, br.read());
            assertEquals(0, br.getLineNumber());
            assertEquals(EOF, br.peek());
            assertEquals(0, br.getLineNumber());
            assertEquals(EOF, br.getLastChar());
            assertNull(br.readLine());
            assertEquals(0, br.getLineNumber());
            assertEquals(0, br.read(new char[10], 0, 0));
            assertEquals(0, br.getLineNumber());
        }
    }

    @Test
    void testEofPreservesPositionsAndLineNumber() throws IOException {
        try (ExtendedBufferedReader reader = new ExtendedBufferedReader(new StringReader("a\r\né"), StandardCharsets.UTF_8, true)) {
            final char[] chars = new char[4];
            assertEquals(chars.length, reader.read(chars));
            for (int i = 0; i < 2; i++) {
                assertEquals(EOF, reader.read(chars));
                assertEquals(4, reader.getPosition());
                assertEquals(2, reader.getLineNumber());
                assertEquals(EOF, reader.read());
                assertEquals(4, reader.getPosition());
                assertEquals(2, reader.getLineNumber());
                assertEquals(5, reader.getBytesRead());
            }
        }
    }

    @Test
    void testExpiredMark() throws IOException {
        try (ExtendedBufferedReader reader = new ExtendedBufferedReader(new ChunkedReader("abc"))) {
            assertTrue(reader.markSupported());
            assertThrows(IllegalArgumentException.class, () -> reader.mark(-1));
            assertThrows(IOException.class, reader::reset);
            reader.mark(1);
            assertEquals('a', reader.read());
            assertFalse(reader.ready());
            assertEquals('b', reader.read());
            assertThrows(IOException.class, reader::reset);
        }
    }

    @Test
    void testInterruptedBulkReadPreservesBufferedCharacters() throws IOException {
        final StringReader source = new StringReader("aé\r\nb") {
            private int calls;

            @Override
            public int read(final char[] buf, final int offset, final int length) throws IOException {
                if (++calls == 2) {
                    throw new InterruptedIOException();
                }
                return super.read(buf, offset, Math.min(3, length));
            }
        };
        try (ExtendedBufferedReader reader = new ExtendedBufferedReader(source, StandardCharsets.UTF_8, true)) {
            assertEquals('a', reader.read());
            final char[] chars = new char[4];
            assertThrows(InterruptedIOException.class, () -> reader.read(chars));
            assertEquals(1, reader.getPosition());
            assertEquals(1, reader.getBytesRead());
            assertEquals('é', reader.peek());
            assertEquals(chars.length, reader.read(chars));
            assertArrayEquals("é\r\nb".toCharArray(), chars);
            assertEquals(5, reader.getPosition());
            assertEquals(6, reader.getBytesRead());
            assertEquals(2, reader.getLineNumber());
        }
    }

    @Test
    void testLookaheadLargerThanBuffer() throws IOException {
        final String text = StringUtils.repeat('a', IOUtils.DEFAULT_BUFFER_SIZE + 1) + "b";
        final char[] chars = new char[text.length()];
        try (ExtendedBufferedReader reader = createBufferedReader(text)) {
            assertEquals(chars.length, reader.peek(chars));
            assertArrayEquals(text.toCharArray(), chars);
            assertEquals(0, reader.getPosition());
            assertEquals(chars.length, reader.read(chars));
            assertArrayEquals(text.toCharArray(), chars);
            assertEquals(EOF, reader.read());
        }
    }

    @Test
    void testMarkAndResetAcrossRefills() throws IOException {
        try (ExtendedBufferedReader reader = new ExtendedBufferedReader(new ChunkedReader("a\r\né😀"), StandardCharsets.UTF_8, true)) {
            assertEquals('a', reader.read());
            reader.mark(5);
            assertEquals(5, reader.read(new char[5]));
            assertEquals(9, reader.getBytesRead());
            assertEquals(2, reader.getLineNumber());
            reader.reset();
            assertEquals('a', reader.getLastChar());
            assertEquals(1, reader.getBytesRead());
            assertEquals(1, reader.getPosition());
            assertEquals(1, reader.getLineNumber());
            assertEquals('\r', reader.read());
            assertEquals('\n', reader.peek());
            assertEquals(2, reader.getBytesRead());
        }
    }

    @Test
    void testPeekAcrossRefillsPreservesMark() throws IOException {
        try (ExtendedBufferedReader reader = new ExtendedBufferedReader(new ChunkedReader("aé\nxyz"), StandardCharsets.UTF_8, true)) {
            assertEquals('a', reader.read());
            reader.mark(6);
            assertEquals('é', reader.read());
            assertEquals('\n', reader.read());
            final char[] ahead = new char[3];
            assertEquals(3, reader.peek(ahead));
            assertArrayEquals("xyz".toCharArray(), ahead);
            assertEquals(3, reader.getPosition());
            assertEquals(4, reader.getBytesRead());
            reader.reset();
            assertEquals(1, reader.getPosition());
            assertEquals(1, reader.getBytesRead());
            assertEquals('a', reader.getLastChar());
            assertEquals('é', reader.read());
            final char[] rest = new char[4];
            assertEquals(4, reader.read(rest));
            assertArrayEquals("\nxyz".toCharArray(), rest);
            assertEquals(7, reader.getBytesRead());
        }
    }

    @Test
    void testPeekArrayPastEndOfChunkedReader() throws Exception {
        try (ExtendedBufferedReader br = new ExtendedBufferedReader(new ChunkedReader("ab"))) {
            final char[] peeked = new char[4];
            assertEquals(2, br.peek(peeked));
            assertEquals('a', peeked[0]);
            assertEquals('b', peeked[1]);
        }
    }

    @Test
    void testReadAndPeekArrayFromChunkedReader() throws Exception {
        try (ExtendedBufferedReader br = new ExtendedBufferedReader(new ChunkedReader("abcdef"))) {
            final char[] peeked = new char[3];
            assertEquals(3, br.peek(peeked));
            assertArrayEquals(new char[] { 'a', 'b', 'c' }, peeked);
            final char[] read = new char[3];
            assertEquals(3, br.read(read, 0, 3));
            assertArrayEquals(new char[] { 'a', 'b', 'c' }, read);
        }
    }

    @Test
    void testReadArrayPastEndOfChunkedReader() throws Exception {
        try (ExtendedBufferedReader br = new ExtendedBufferedReader(new ChunkedReader("ab"))) {
            final char[] read = new char[4];
            assertEquals(2, br.read(read, 0, 4));
            assertEquals('a', read[0]);
            assertEquals('b', read[1]);
            assertEquals(EOF, br.read(read, 0, 4));
        }
    }

    /*
     * Test to illustrate https://issues.apache.org/jira/browse/CSV-75
     */
    @Test
    void testReadChar() throws Exception {
        final String test = "a" + LF + "b" + CR + "c" + LF + LF + "d" + CR + CR + "e" + LFCR + "f " + CRLF;
        // EOL eol EOL EOL eol eol EOL+CR EOL
        final int eolCount = 9;

        try (ExtendedBufferedReader br = createBufferedReader(test)) {
            assertEquals(0, br.getLineNumber());
            int lineCount = 0;
            while (br.readLine() != null) {
                // consume all
                lineCount++;
            }
            assertEquals(eolCount, br.getLineNumber());
            assertEquals(lineCount, br.getLineNumber());
        }
        try (ExtendedBufferedReader br = createBufferedReader(test)) {
            assertEquals(0, br.getLineNumber());
            int readCount = 0;
            while (br.read() != EOF) {
                // consume all
                readCount++;
            }
            assertEquals(eolCount, br.getLineNumber());
            assertEquals(readCount, test.length());
        }
        try (ExtendedBufferedReader br = createBufferedReader(test)) {
            assertEquals(0, br.getLineNumber());
            final char[] buff = new char[10];
            while (br.read(buff, 0, 3) != EOF) {
                // consume all
            }
            assertEquals(eolCount, br.getLineNumber());
        }
    }

    @Test
    void testReadingInDifferentBuffer() throws Exception {
        final char[] tmp1 = new char[2];
        final char[] tmp2 = new char[4];
        try (ExtendedBufferedReader reader = createBufferedReader("1\r\n2\r\n")) {
            reader.read(tmp1, 0, 2);
            reader.read(tmp2, 2, 2);
            assertEquals(2, reader.getLineNumber());
        }
    }

    @Test
    void testReadingRepeatedCharactersWithByteTracking() throws IOException {
        final String text = "éÿé\u0000ÿé";
        for (final Charset charset : new Charset[] { StandardCharsets.ISO_8859_1, StandardCharsets.UTF_16, StandardCharsets.UTF_16LE }) {
            try (ExtendedBufferedReader reader = new ExtendedBufferedReader(new StringReader(text), charset, true)) {
                final int width = charset == StandardCharsets.ISO_8859_1 ? 1 : 2;
                assertEquals('é', reader.peek());
                assertEquals('é', reader.read());
                assertEquals(width, reader.getBytesRead());
                reader.consume(2);
                assertEquals(3 * width, reader.getBytesRead());
                assertEquals(3, reader.read(new char[3]));
                assertEquals(text.length() * width, reader.getBytesRead());
            }
        }
    }

    @Test
    void testReadingSupplementaryCharacterTracksBytes() throws Exception {
        final String input = "😀";
        final char[] buffer = new char[input.length()];
        try (ExtendedBufferedReader reader = new ExtendedBufferedReader(new StringReader(input), StandardCharsets.UTF_8, true)) {
            assertEquals(input.length(), reader.read(buffer, 0, buffer.length));
            assertArrayEquals(input.toCharArray(), buffer);
            assertEquals(input.getBytes(StandardCharsets.UTF_8).length, reader.getBytesRead());
            assertEquals(input.length(), reader.getPosition());
            assertEquals(input.charAt(input.length() - 1), reader.getLastChar());
        }
    }

    @Test
    void testReadingUtf8ByteLengths() throws IOException {
        final String text = "\u0000\u007f\u0080\u07ff\u0800\ud7ff\ue000\uffff😀";
        try (ExtendedBufferedReader reader = new ExtendedBufferedReader(new ChunkedReader(text), StandardCharsets.UTF_8, true)) {
            for (int i = 0; i < text.length(); i++) {
                final long before = reader.getBytesRead();
                assertEquals(text.charAt(i), reader.peek());
                assertEquals(before, reader.getBytesRead());
                assertEquals(text.charAt(i), reader.read());
                if (!Character.isHighSurrogate(text.charAt(i))) {
                    assertEquals(text.substring(0, i + 1).getBytes(StandardCharsets.UTF_8).length, reader.getBytesRead());
                } else {
                    assertEquals(before, reader.getBytesRead());
                }
            }
            assertEquals(EOF, reader.read());
            assertEquals(text.getBytes(StandardCharsets.UTF_8).length, reader.getBytesRead());
        }
        try (ExtendedBufferedReader reader = new ExtendedBufferedReader(new StringReader("\udc00"), StandardCharsets.UTF_8, true)) {
            assertThrows(CharacterCodingException.class, reader::peek);
            assertThrows(CharacterCodingException.class, reader::read);
        }
    }

    @Test
    void testReadLine() throws Exception {
        try (ExtendedBufferedReader br = createBufferedReader("")) {
            assertNull(br.readLine());
        }
        try (ExtendedBufferedReader br = createBufferedReader("\n")) {
            assertEquals("", br.readLine());
            assertNull(br.readLine());
        }
        try (ExtendedBufferedReader br = createBufferedReader("foo\n\nhello")) {
            assertEquals(0, br.getLineNumber());
            assertEquals("foo", br.readLine());
            assertEquals(1, br.getLineNumber());
            assertEquals("", br.readLine());
            assertEquals(2, br.getLineNumber());
            assertEquals("hello", br.readLine());
            assertEquals(3, br.getLineNumber());
            assertNull(br.readLine());
            assertEquals(3, br.getLineNumber());
        }
        try (ExtendedBufferedReader br = createBufferedReader("foo\n\nhello")) {
            assertEquals('f', br.read());
            assertEquals('o', br.peek());
            assertEquals("oo", br.readLine());
            assertEquals(1, br.getLineNumber());
            assertEquals('\n', br.peek());
            assertEquals("", br.readLine());
            assertEquals(2, br.getLineNumber());
            assertEquals('h', br.peek());
            assertEquals("hello", br.readLine());
            assertNull(br.readLine());
            assertEquals(3, br.getLineNumber());
        }
        try (ExtendedBufferedReader br = createBufferedReader("foo\rbaar\r\nfoo")) {
            assertEquals("foo", br.readLine());
            assertEquals('b', br.peek());
            assertEquals("baar", br.readLine());
            assertEquals('f', br.peek());
            assertEquals("foo", br.readLine());
            assertNull(br.readLine());
        }
    }

    @Test
    void testReadLookahead1() throws Exception {
        try (ExtendedBufferedReader br = createBufferedReader("1\n2\r3\n")) {
            assertEquals(0, br.getLineNumber());
            assertEquals('1', br.peek());
            assertEquals(UNDEFINED, br.getLastChar());
            assertEquals(0, br.getLineNumber());
            assertEquals('1', br.read()); // Start line 1
            assertEquals('1', br.getLastChar());

            assertEquals(1, br.getLineNumber());
            assertEquals('\n', br.peek());
            assertEquals(1, br.getLineNumber());
            assertEquals('1', br.getLastChar());
            assertEquals('\n', br.read());
            assertEquals(1, br.getLineNumber());
            assertEquals('\n', br.getLastChar());
            assertEquals(1, br.getLineNumber());

            assertEquals('2', br.peek());
            assertEquals(1, br.getLineNumber());
            assertEquals('\n', br.getLastChar());
            assertEquals(1, br.getLineNumber());
            assertEquals('2', br.read()); // Start line 2
            assertEquals(2, br.getLineNumber());
            assertEquals('2', br.getLastChar());

            assertEquals('\r', br.peek());
            assertEquals(2, br.getLineNumber());
            assertEquals('2', br.getLastChar());
            assertEquals('\r', br.read());
            assertEquals('\r', br.getLastChar());
            assertEquals(2, br.getLineNumber());

            assertEquals('3', br.peek());
            assertEquals('\r', br.getLastChar());
            assertEquals('3', br.read()); // Start line 3
            assertEquals('3', br.getLastChar());
            assertEquals(3, br.getLineNumber());

            assertEquals('\n', br.peek());
            assertEquals(3, br.getLineNumber());
            assertEquals('3', br.getLastChar());
            assertEquals('\n', br.read());
            assertEquals(3, br.getLineNumber());
            assertEquals('\n', br.getLastChar());
            assertEquals(3, br.getLineNumber());

            assertEquals(EOF, br.peek());
            assertEquals('\n', br.getLastChar());
            assertEquals(EOF, br.read());
            assertEquals(EOF, br.getLastChar());
            assertEquals(EOF, br.read());
            assertEquals(EOF, br.peek());
            assertEquals(3, br.getLineNumber());

        }
    }

    @Test
    void testReadLookahead2() throws Exception {
        final char[] ref = new char[5];
        final char[] res = new char[5];

        try (ExtendedBufferedReader br = createBufferedReader("abcdefg")) {
            ref[0] = 'a';
            ref[1] = 'b';
            ref[2] = 'c';
            assertEquals(3, br.read(res, 0, 3));
            assertArrayEquals(ref, res);
            assertEquals('c', br.getLastChar());

            assertEquals('d', br.peek());
            ref[4] = 'd';
            assertEquals(1, br.read(res, 4, 1));
            assertArrayEquals(ref, res);
            assertEquals('d', br.getLastChar());
        }
    }
}
