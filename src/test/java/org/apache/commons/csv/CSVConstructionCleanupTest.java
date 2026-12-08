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
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.FilterReader;
import java.io.IOException;
import java.io.Reader;
import java.net.URI;
import java.nio.channels.Channels;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.charset.UnmappableCharacterException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.stream.Stream;

import org.apache.commons.csv.CleanupTestSupport.Failure;
import org.apache.commons.csv.CleanupTestSupport.TestInputStream;
import org.apache.commons.csv.CleanupTestSupport.TestReader;
import org.apache.commons.csv.CleanupTestSupport.TestWriter;
import org.apache.commons.csv.CleanupTestSupport.TrackingProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests resource ownership and cleanup when constructing printers and parsers.
 */
class CSVConstructionCleanupTest {
    /**
     * Parser factories that acquire their own input streams.
     */
    private enum Factory {
        PATH, FILE, URL;

        CSVParser parse(final TrackingProvider provider) throws IOException {
            return parse(provider, StandardCharsets.UTF_8);
        }

        CSVParser parse(final TrackingProvider provider, final Charset charset) throws IOException {
            final CSVFormat format = CSVFormat.DEFAULT.builder().setHeader().get();
            switch (this) {
            case PATH:
                return CSVParser.parse(provider.path, charset, format);
            case FILE:
                return CSVParser.parse(provider.file, charset, format);
            default:
                return CSVParser.parse(provider.url(), charset, format);
            }
        }
    }

    /**
     * Builder origins with different resource ownership rules.
     */
    private enum Origin {
        PATH, FILE, FILE_URI, READER, INPUT_STREAM, CUSTOM;

        boolean owned() {
            return this == PATH || this == FILE || this == FILE_URI;
        }

        void configure(final CSVParser.Builder builder, final TestReader reader) {
            switch (this) {
            case PATH:
                builder.setPath(Paths.get("cleanup.csv"));
                break;
            case FILE:
                builder.setFile("cleanup.csv");
                break;
            case FILE_URI:
                builder.setURI(URI.create("file:///cleanup.csv"));
                break;
            case READER:
                builder.setReader(reader);
                break;
            case INPUT_STREAM:
                builder.setInputStream(new TestInputStream(""));
                break;
            default:
                // A custom builder can provide a reader without an origin.
                break;
            }
        }
    }

    /**
     * Supplies an observable reader while retaining the configured origin's ownership semantics.
     */
    private static final class TrackingBuilder extends CSVParser.Builder {
        TestReader reader = new TestReader("A,,C\n");

        @Override
        public Reader getReader() {
            return reader;
        }
    }

    @TempDir
    private Path tempDir;

    static Stream<Arguments> builderFailures() {
        return Stream.of(Origin.values()).flatMap(origin -> Stream.of(Failure.IO, Failure.RUNTIME, Failure.ERROR, Failure.NO_SUPPRESSION)
            .map(failure -> Arguments.of(origin, failure)));
    }

    static Stream<Arguments> factoryDecoderFailures() {
        return Stream.of(Factory.values()).flatMap(factory -> Stream.of(Failure.RUNTIME, Failure.ERROR, Failure.NO_SUPPRESSION)
            .flatMap(failure -> Stream.of(false, true).map(same -> Arguments.of(factory, failure, same))));
    }

    static Stream<Arguments> factoryFailures() {
        return Stream.of(Factory.values()).flatMap(factory -> Stream.of(Failure.IO, Failure.RUNTIME, Failure.ERROR, Failure.NO_SUPPRESSION)
            .flatMap(primary -> Stream.of(Failure.NONE, Failure.IO, Failure.RUNTIME, Failure.ERROR)
                .map(cleanup -> Arguments.of(factory, primary, cleanup))));
    }

    static Stream<Arguments> factorySameFailures() {
        return Stream.of(Factory.values()).flatMap(factory -> Stream.of(Failure.IO, Failure.RUNTIME, Failure.ERROR, Failure.NO_SUPPRESSION)
            .map(failure -> Arguments.of(factory, failure)));
    }

    static Stream<Arguments> printerFailures() {
        return Stream.of(false, true).flatMap(file -> Stream.of(false, true).flatMap(comments ->
            Stream.of(Failure.IO, Failure.RUNTIME, Failure.ERROR, Failure.NO_SUPPRESSION).flatMap(failure ->
                Stream.of(Failure.NONE, Failure.IO, Failure.RUNTIME, Failure.ERROR).map(cleanup -> Arguments.of(file, comments, failure, cleanup)))));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testBuilderDefaultFileAndPath(final boolean file) {
        final TrackingProvider provider = new TrackingProvider();
        provider.input = new TestInputStream("A,,C\n");
        final CSVParser.Builder builder = CSVParser.builder().setFormat(CSVFormat.DEFAULT.builder().setHeader().get());
        if (file) {
            builder.setFile(provider.file);
        } else {
            builder.setPath(provider.path);
        }
        assertThrows(IllegalArgumentException.class, builder::get);
        assertEquals(1, provider.opens);
        assertEquals(1, provider.input.closeCount);
    }

    @Test
    void testBuilderDefaultAcquisitionFailure() {
        final TrackingProvider provider = new TrackingProvider();
        provider.openFailure = new IOException("open");
        assertOutcome(provider.openFailure, () -> CSVParser.builder().setPath(provider.path).get());
        assertEquals(1, provider.opens);
        assertEquals(0, provider.input.closeCount);
    }

    @Test
    void testBuilderFileUriClosesAcquiredReader() throws IOException {
        final Path file = Files.write(tempDir.resolve("invalid.csv"), "A,,C\n".getBytes(StandardCharsets.UTF_8));
        final int[] closes = {0};
        final Reader[] acquired = {null};
        final CSVParser.Builder builder = new CSVParser.Builder() {
            @Override
            public Reader getReader() throws IOException {
                acquired[0] = super.getReader();
                return new FilterReader(acquired[0]) {
                    @Override
                    public void close() throws IOException {
                        closes[0]++;
                        super.close();
                    }
                };
            }
        };
        builder.setURI(file.toUri()).setFormat(CSVFormat.DEFAULT.builder().setHeader().get());
        try {
            assertThrows(IllegalArgumentException.class, builder::get);
            assertEquals(1, closes[0]);
        } finally {
            // Release the real reader even if the regression reappears.
            if (acquired[0] != null) {
                acquired[0].close();
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Origin.class)
    void testBuilderEncoderInitializationFailure(final Origin origin) {
        final TrackingBuilder builder = new TrackingBuilder();
        origin.configure(builder, builder.reader);
        final AssertionError failure = new AssertionError("encoder");
        builder.setTrackBytes(true).setCharset(new Charset("cleanup", null) {
            @Override
            public boolean contains(final Charset cs) {
                return false;
            }
            @Override
            public CharsetDecoder newDecoder() {
                return StandardCharsets.UTF_8.newDecoder();
            }
            @Override
            public CharsetEncoder newEncoder() {
                throw failure;
            }
        });
        assertSame(failure, assertThrows(AssertionError.class, builder::get));
        assertEquals(origin.owned() ? 1 : 0, builder.reader.closeCount);
    }

    @ParameterizedTest
    @MethodSource("builderFailures")
    void testBuilderFailures(final Origin origin, final Failure failureType) {
        final TrackingBuilder builder = new TrackingBuilder();
        origin.configure(builder, builder.reader);
        builder.setFormat(CSVFormat.DEFAULT.builder().setHeader().get());
        final Throwable failure = failureType.create();
        builder.reader.readFailure = failure;
        builder.reader.closeFailure = new AssertionError("close");
        assertOutcome(failure, builder::get);
        assertEquals(origin.owned() ? 1 : 0, builder.reader.closeCount);
        assertArrayEquals(origin.owned() && failureType != Failure.NO_SUPPRESSION ? new Throwable[] {builder.reader.closeFailure} : new Throwable[0],
            failure.getSuppressed());
    }

    @ParameterizedTest
    @EnumSource(Origin.class)
    void testBuilderInvalidHeadersAndSameFailure(final Origin origin) {
        final TrackingBuilder builder = new TrackingBuilder();
        origin.configure(builder, builder.reader);
        builder.setFormat(CSVFormat.DEFAULT.builder().setHeader().setDuplicateHeaderMode(DuplicateHeaderMode.DISALLOW).get());
        assertThrows(IllegalArgumentException.class, builder::get);
        assertEquals(origin.owned() ? 1 : 0, builder.reader.closeCount);
        builder.reader = new TestReader("A,A\n");
        assertThrows(IllegalArgumentException.class, builder::get);
        assertEquals(origin.owned() ? 1 : 0, builder.reader.closeCount);
        builder.reader = new TestReader("");
        builder.reader.readFailure = new IOException("read");
        builder.reader.closeFailure = builder.reader.readFailure;
        assertOutcome(builder.reader.readFailure, builder::get);
        assertArrayEquals(new Throwable[0], builder.reader.readFailure.getSuppressed());
        assertEquals(origin.owned() ? 1 : 0, builder.reader.closeCount);
    }

    @Test
    void testBuilderReuseUpdatesOwnership() {
        final TrackingBuilder builder = new TrackingBuilder();
        builder.setFormat(CSVFormat.DEFAULT.builder().setHeader().get());
        for (final Origin origin : new Origin[] {Origin.PATH, Origin.READER, Origin.FILE, Origin.INPUT_STREAM, Origin.FILE_URI}) {
            builder.reader = new TestReader("A,,C\n");
            origin.configure(builder, builder.reader);
            assertThrows(IllegalArgumentException.class, builder::get);
            assertEquals(origin.owned() ? 1 : 0, builder.reader.closeCount);
        }
    }

    @ParameterizedTest
    @EnumSource(Origin.class)
    void testBuilderSuccessTransfersOwnership(final Origin origin) throws IOException {
        final TrackingBuilder builder = new TrackingBuilder();
        builder.reader = new TestReader("A,B\n1,2\n");
        origin.configure(builder, builder.reader);
        builder.setFormat(CSVFormat.DEFAULT.builder().setHeader().get());
        try (CSVParser parser = builder.get()) {
            assertEquals(Arrays.asList("A", "B"), parser.getHeaderNames());
            assertEquals(1, parser.getRecords().size());
            assertEquals(0, builder.reader.closeCount);
        }
        assertEquals(1, builder.reader.closeCount);
    }

    @Test
    void testCallerSuppliedInputsRemainOpenOnFailure() {
        final CSVFormat format = CSVFormat.DEFAULT.builder().setHeader().get();
        final TestReader reader = new TestReader("A,,C\n");
        final TestInputStream input = new TestInputStream("A,,C\n");
        final TestInputStream directInput = new TestInputStream("A,,C\n");
        final TestInputStream channelInput = new TestInputStream("A,,C\n");
        assertThrows(IllegalArgumentException.class, () -> CSVParser.builder().setReader(reader).setFormat(format).get());
        assertThrows(IllegalArgumentException.class, () -> CSVParser.builder().setInputStream(input).setFormat(format).get());
        assertThrows(IllegalArgumentException.class, () -> CSVParser.parse(directInput, StandardCharsets.UTF_8, format));
        assertThrows(IllegalArgumentException.class, () -> CSVParser.builder().setChannel(Channels.newChannel(channelInput)).setFormat(format).get());
        assertEquals(0, reader.closeCount);
        assertEquals(0, input.closeCount);
        assertEquals(0, directInput.closeCount);
        assertEquals(0, channelInput.closeCount);
    }

    @ParameterizedTest
    @EnumSource(Factory.class)
    void testFactoryAcquisitionFailure(final Factory factory) {
        final TrackingProvider provider = new TrackingProvider();
        provider.openFailure = new IOException("open");
        assertOutcome(provider.openFailure, () -> factory.parse(provider));
        assertEquals(1, provider.opens);
        assertEquals(0, provider.input.closeCount);
    }

    @ParameterizedTest
    @MethodSource("factoryDecoderFailures")
    void testFactoryDecoderFailureClosesAcquiredStream(final Factory factory, final Failure failureType, final boolean sameFailure) {
        final TrackingProvider provider = new TrackingProvider();
        final Throwable failure = failureType.create();
        final IOException existing = new IOException("earlier failure");
        failure.addSuppressed(existing);
        provider.input.closeFailure = sameFailure ? failure : new AssertionError("close");
        final Charset charset = new Charset("failing-decoder", null) {
            @Override
            public boolean contains(final Charset cs) {
                return false;
            }

            @Override
            public CharsetDecoder newDecoder() {
                if (failure instanceof Error) {
                    throw (Error) failure;
                }
                throw (RuntimeException) failure;
            }

            @Override
            public CharsetEncoder newEncoder() {
                return StandardCharsets.UTF_8.newEncoder();
            }
        };

        assertOutcome(failure, () -> factory.parse(provider, charset));

        assertEquals(1, provider.opens);
        assertEquals(0, provider.input.reads, "Decoder construction fails before a reader or parser can consume input");
        assertEquals(1, provider.input.closeCount);
        final Throwable[] suppressed;
        if (failureType == Failure.NO_SUPPRESSION) {
            suppressed = new Throwable[0];
        } else {
            suppressed = sameFailure ? new Throwable[] {existing} : new Throwable[] {existing, provider.input.closeFailure};
        }
        assertArrayEquals(suppressed, failure.getSuppressed());
    }

    @ParameterizedTest
    @MethodSource("factoryFailures")
    void testFactoryFailures(final Factory factory, final Failure primary, final Failure cleanup) {
        final TrackingProvider provider = new TrackingProvider();
        provider.input.readFailure = primary.create();
        provider.input.closeFailure = cleanup.create();
        assertOutcome(provider.input.readFailure, () -> factory.parse(provider));
        assertEquals(1, provider.opens);
        assertEquals(1, provider.input.closeCount);
        assertArrayEquals(cleanup != Failure.NONE && primary != Failure.NO_SUPPRESSION ? new Throwable[] {provider.input.closeFailure} : new Throwable[0],
            provider.input.readFailure.getSuppressed());
    }

    @ParameterizedTest
    @MethodSource("factorySameFailures")
    void testFactorySameFailure(final Factory factory, final Failure failure) {
        final TrackingProvider provider = new TrackingProvider();
        provider.input.readFailure = failure.create();
        provider.input.closeFailure = provider.input.readFailure;
        assertOutcome(provider.input.readFailure, () -> factory.parse(provider));
        assertEquals(1, provider.input.closeCount);
        assertArrayEquals(new Throwable[0], provider.input.readFailure.getSuppressed());
    }

    @ParameterizedTest
    @EnumSource(Factory.class)
    void testFactorySuccessTransfersOwnership(final Factory factory) throws IOException {
        final TrackingProvider provider = new TrackingProvider();
        try (CSVParser parser = factory.parse(provider)) {
            assertEquals(1, parser.getRecords().size());
            assertEquals(0, provider.input.closeCount);
        }
        assertEquals(1, provider.input.closeCount);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testPrinterAcquisitionFailure(final boolean file) {
        final TrackingProvider provider = new TrackingProvider();
        provider.openFailure = new IOException("open");
        assertOutcome(provider.openFailure, () -> {
            if (file) {
                CSVFormat.DEFAULT.print(provider.file, StandardCharsets.UTF_8);
            } else {
                CSVFormat.DEFAULT.print(provider.path, StandardCharsets.UTF_8);
            }
        });
        assertEquals(1, provider.opens);
        assertEquals(0, provider.output.closeCount);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testPrinterBorrowedOutputRemainsOpen(final boolean direct) {
        final TestWriter writer = new TestWriter();
        writer.writeFailure = new IOException("header");
        final CSVFormat format = CSVFormat.DEFAULT.builder().setHeader("header").get();
        assertOutcome(writer.writeFailure, () -> {
            if (direct) {
                new CSVPrinter(writer, format);
            } else {
                format.print(writer);
            }
        });
        assertEquals(0, writer.closeCount);
    }

    @Test
    void testPrinterEncodingFailureClosesOutput() {
        final TrackingProvider provider = new TrackingProvider();
        final char[] header = new char[20000];
        Arrays.fill(header, 'a');
        header[0] = '\u00e9';
        final CSVFormat format = CSVFormat.DEFAULT.builder().setHeader(new String(header)).get();
        assertThrows(UnmappableCharacterException.class, () -> format.print(provider.path, StandardCharsets.US_ASCII));
        assertEquals(1, provider.output.closeCount);
    }

    @ParameterizedTest
    @MethodSource("printerFailures")
    void testPrinterFailures(final boolean file, final boolean comments, final Failure failureType, final Failure cleanupType) {
        final TrackingProvider provider = new TrackingProvider();
        final Throwable failure = failureType.create();
        provider.output.writeFailure = failure;
        provider.output.closeFailure = cleanupType.create();
        final char[] header = new char[20000];
        Arrays.fill(header, 'a');
        final CSVFormat.Builder builder = CSVFormat.DEFAULT.builder();
        if (comments) {
            builder.setCommentMarker('#').setHeaderComments(new String(header));
        } else {
            builder.setHeader(new String(header));
        }
        final CSVFormat format = builder.get();
        assertOutcome(failure, () -> {
            if (file) {
                format.print(provider.file, StandardCharsets.UTF_8);
            } else {
                format.print(provider.path, StandardCharsets.UTF_8);
            }
        });
        assertEquals(1, provider.output.closeCount);
        final Throwable[] suppressed = failureType == Failure.NO_SUPPRESSION || cleanupType == Failure.NONE ? new Throwable[0] :
            new Throwable[] {provider.output.closeFailure};
        assertArrayEquals(suppressed, failure.getSuppressed());
    }

    @Test
    void testPrinterPreservesExistingSuppressedFailure() {
        final TrackingProvider provider = new TrackingProvider();
        final IOException writeFailure = new IOException("header write failed");
        final IOException existing = new IOException("earlier failure");
        final IOException closeFailure = new IOException("close failed");
        writeFailure.addSuppressed(existing);
        provider.output.writeFailure = writeFailure;
        provider.output.closeFailure = closeFailure;
        final char[] header = new char[20000];
        Arrays.fill(header, 'a');
        final CSVFormat format = CSVFormat.DEFAULT.builder().setHeader(new String(header)).get();

        assertOutcome(writeFailure, () -> format.print(provider.path, StandardCharsets.UTF_8));

        assertEquals(1, provider.output.closeCount);
        assertArrayEquals(new Throwable[] {existing, closeFailure}, writeFailure.getSuppressed());
    }

    @Test
    void testPrinterSameFailureAndSuccessfulOwnershipTransfer() throws IOException {
        final TrackingProvider provider = new TrackingProvider();
        final char[] header = new char[20000];
        Arrays.fill(header, 'a');
        final CSVFormat format = CSVFormat.DEFAULT.builder().setHeader(new String(header)).get();
        final IOException failure = new IOException("write and close");
        provider.output.writeFailure = failure;
        provider.output.closeFailure = failure;
        assertOutcome(failure, () -> format.print(provider.path, StandardCharsets.UTF_8));
        assertEquals(1, provider.output.closeCount);
        assertArrayEquals(new Throwable[0], failure.getSuppressed());
        final TrackingProvider success = new TrackingProvider();
        try (CSVPrinter printer = format.print(success.path, StandardCharsets.UTF_8)) {
            printer.printRecord("value");
            assertEquals(0, success.output.closeCount);
        }
        assertEquals(1, success.output.closeCount);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testPrinterSuccessWritesCompleteOutput(final boolean file) throws IOException {
        final TrackingProvider provider = new TrackingProvider();
        final CSVFormat format = CSVFormat.DEFAULT.builder().setHeader("header").get();
        try (CSVPrinter printer = file ? format.print(provider.file, StandardCharsets.UTF_8) : format.print(provider.path, StandardCharsets.UTF_8)) {
            printer.printRecord("value");
            assertEquals(0, provider.output.closeCount);
        }
        assertEquals(1, provider.opens);
        assertEquals(1, provider.output.closeCount);
        final String separator = format.getRecordSeparator();
        assertEquals("header" + separator + "value" + separator, new String(provider.output.bytes.toByteArray(), StandardCharsets.UTF_8));
    }
}
