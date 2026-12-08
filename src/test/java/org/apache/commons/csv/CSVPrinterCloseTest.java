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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.Closeable;
import java.io.Flushable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests {@link CSVPrinter} cleanup and exception handling.
 */
class CSVPrinterCloseTest {

    /** An output that supports closing but not flushing. */
    private static final class CloseableAppendable extends LifecycleAppendable implements Closeable {
        // The inherited lifecycle methods implement Closeable.
    }

    /** An output that supports both closing and flushing. */
    private static final class CloseableFlushableAppendable extends LifecycleAppendable implements Closeable, Flushable {
        // The inherited lifecycle methods implement both interfaces.
    }

    /** The close entry points and auto-flush settings, with their expected flush behavior. */
    private enum CloseMode {
        DEFAULT(false, null, false),
        DEFAULT_AUTO_FLUSH(true, null, true),
        EXPLICIT_FALSE(false, false, false),
        EXPLICIT_FALSE_AUTO_FLUSH(true, false, true),
        EXPLICIT_TRUE(false, true, true),
        EXPLICIT_TRUE_AUTO_FLUSH(true, true, true);

        private final boolean autoFlush;
        private final Boolean flush;
        private final boolean flushExpected;

        CloseMode(final boolean autoFlush, final Boolean flush, final boolean flushExpected) {
            this.autoFlush = autoFlush;
            this.flush = flush;
            this.flushExpected = flushExpected;
        }

        void close(final CSVPrinter printer) throws IOException {
            if (flush == null) {
                printer.close();
            } else {
                printer.close(flush);
            }
        }
    }

    /** Creates a fresh failure for each test invocation. */
    private enum Failure {
        NONE(() -> null),
        IO_EXCEPTION(IOException::new),
        RUNTIME_EXCEPTION(IllegalStateException::new),
        ERROR(AssertionError::new);

        private final Supplier<Throwable> supplier;

        Failure(final Supplier<Throwable> supplier) {
            this.supplier = supplier;
        }

        Throwable create() {
            return supplier.get();
        }
    }

    /** An output that supports flushing but not closing. */
    private static final class FlushableAppendable extends LifecycleAppendable implements Flushable {
        // The inherited lifecycle methods implement Flushable.
    }

    /** Records lifecycle calls; subclasses opt in to Closeable and Flushable independently. */
    private static class LifecycleAppendable implements Appendable {

        private final List<String> calls = new ArrayList<>();
        private Throwable flushFailure;
        private Throwable closeFailure;

        @Override
        public Appendable append(final char ch) {
            return this;
        }

        @Override
        public Appendable append(final CharSequence csq) {
            return this;
        }

        @Override
        public Appendable append(final CharSequence csq, final int start, final int end) {
            return this;
        }

        public void close() throws IOException {
            calls.add("close");
            throwFailure(closeFailure);
        }

        public void flush() throws IOException {
            calls.add("flush");
            throwFailure(flushFailure);
        }
    }

    /** A primary failure that cannot retain suppressed exceptions. */
    private static final class SuppressionDisabledException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        SuppressionDisabledException() {
            super("flush failed", null, false, true);
        }
    }

    private static void assertOutcome(final Throwable expected, final Executable operation) {
        if (expected == null) {
            assertDoesNotThrow(operation);
        } else {
            assertSame(expected, assertThrows(expected.getClass(), operation));
        }
    }

    static Stream<Arguments> lifecycleFailures() {
        return Stream.of(CloseMode.values()).flatMap(mode -> Stream.of(Failure.values()).flatMap(flushFailure ->
            Stream.of(Failure.values()).map(closeFailure -> Arguments.of(mode, flushFailure, closeFailure))));
    }

    static Stream<Arguments> sameFailures() {
        return Stream.of(CloseMode.values()).flatMap(mode -> Stream.of(Failure.values()).filter(failure -> failure != Failure.NONE)
            .map(failure -> Arguments.of(mode, failure)));
    }

    static Stream<Arguments> singleFailures() {
        return Stream.of(CloseMode.values()).flatMap(mode -> Stream.of(Failure.values()).map(failure -> Arguments.of(mode, failure)));
    }

    private static void throwFailure(final Throwable failure) throws IOException {
        if (failure instanceof IOException) {
            throw (IOException) failure;
        }
        if (failure instanceof RuntimeException) {
            throw (RuntimeException) failure;
        }
        if (failure instanceof Error) {
            throw (Error) failure;
        }
    }

    @ParameterizedTest
    @MethodSource("lifecycleFailures")
    void testClose(final CloseMode mode, final Failure flushFailure, final Failure closeFailure) throws IOException {
        final LifecycleAppendable output = new CloseableFlushableAppendable();
        output.flushFailure = flushFailure.create();
        output.closeFailure = closeFailure.create();
        final CSVPrinter printer = new CSVPrinter(output, CSVFormat.DEFAULT.builder().setAutoFlush(mode.autoFlush).get());
        final boolean flushFailed = mode.flushExpected && output.flushFailure != null;
        final Throwable expected = flushFailed ? output.flushFailure : output.closeFailure;

        assertOutcome(expected, () -> mode.close(printer));

        assertEquals(mode.flushExpected ? Arrays.asList("flush", "close") : Collections.singletonList("close"), output.calls);
        if (expected != null) {
            final Throwable[] suppressed = flushFailed && output.closeFailure != null ? new Throwable[] {output.closeFailure} : new Throwable[0];
            assertArrayEquals(suppressed, expected.getSuppressed());
        }
    }

    @ParameterizedTest
    @MethodSource("sameFailures")
    void testCloseDoesNotSuppressFailureOnItself(final CloseMode mode, final Failure failure) throws IOException {
        final LifecycleAppendable output = new CloseableFlushableAppendable();
        output.flushFailure = failure.create();
        output.closeFailure = output.flushFailure;
        final CSVPrinter printer = new CSVPrinter(output, CSVFormat.DEFAULT.builder().setAutoFlush(mode.autoFlush).get());

        assertOutcome(output.flushFailure, () -> mode.close(printer));

        assertArrayEquals(new Throwable[0], output.flushFailure.getSuppressed());
        assertEquals(mode.flushExpected ? Arrays.asList("flush", "close") : Collections.singletonList("close"), output.calls);
    }

    @Test
    void testCloseInTryWithResourcesPreservesBodyAndCleanupFailures() {
        final LifecycleAppendable output = new CloseableFlushableAppendable();
        output.flushFailure = new IOException("flush failed");
        output.closeFailure = new IOException("close failed");
        final IOException bodyFailure = new IOException("body failed");

        assertSame(bodyFailure, assertThrows(IOException.class, () -> {
            try (CSVPrinter printer = new CSVPrinter(output, CSVFormat.DEFAULT.builder().setAutoFlush(true).get())) {
                printer.printRecord("record");
                throw bodyFailure;
            }
        }));

        assertArrayEquals(new Throwable[] {output.flushFailure}, bodyFailure.getSuppressed());
        assertArrayEquals(new Throwable[] {output.closeFailure}, output.flushFailure.getSuppressed());
        assertEquals(Arrays.asList("flush", "close"), output.calls);
    }

    @Test
    void testClosePreservesExistingSuppressedFailures() throws IOException {
        final LifecycleAppendable output = new CloseableFlushableAppendable();
        output.flushFailure = new IOException("flush failed");
        output.closeFailure = new AssertionError("close failed");
        final IOException existingFailure = new IOException("earlier failure");
        output.flushFailure.addSuppressed(existingFailure);
        final CSVPrinter printer = new CSVPrinter(output, CSVFormat.DEFAULT);

        assertOutcome(output.flushFailure, () -> printer.close(true));

        assertArrayEquals(new Throwable[] {existingFailure, output.closeFailure}, output.flushFailure.getSuppressed());
        assertEquals(Arrays.asList("flush", "close"), output.calls);
    }

    @ParameterizedTest
    @EnumSource(CloseMode.class)
    void testCloseWithPlainAppendable(final CloseMode mode) throws IOException {
        final StringBuilder output = new StringBuilder();
        final CSVPrinter printer = new CSVPrinter(output, CSVFormat.DEFAULT.builder().setAutoFlush(mode.autoFlush).get());
        printer.printRecord("record");

        assertDoesNotThrow(() -> mode.close(printer));

        assertEquals("record" + CSVFormat.DEFAULT.getRecordSeparator(), output.toString());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testCloseWithSuppressionDisabled(final boolean sameFailure) throws IOException {
        final LifecycleAppendable output = new CloseableFlushableAppendable();
        output.flushFailure = new SuppressionDisabledException();
        output.closeFailure = sameFailure ? output.flushFailure : new AssertionError("close failed");
        final CSVPrinter printer = new CSVPrinter(output, CSVFormat.DEFAULT);

        assertOutcome(output.flushFailure, () -> printer.close(true));

        assertArrayEquals(new Throwable[0], output.flushFailure.getSuppressed());
        assertEquals(Arrays.asList("flush", "close"), output.calls);
    }

    @ParameterizedTest
    @MethodSource("singleFailures")
    void testCloseWithoutCloseable(final CloseMode mode, final Failure failure) throws IOException {
        final LifecycleAppendable output = new FlushableAppendable();
        output.flushFailure = failure.create();
        final CSVPrinter printer = new CSVPrinter(output, CSVFormat.DEFAULT.builder().setAutoFlush(mode.autoFlush).get());

        assertOutcome(mode.flushExpected ? output.flushFailure : null, () -> mode.close(printer));

        assertEquals(mode.flushExpected ? Collections.singletonList("flush") : Collections.emptyList(), output.calls);
        if (output.flushFailure != null) {
            assertArrayEquals(new Throwable[0], output.flushFailure.getSuppressed());
        }
    }

    @ParameterizedTest
    @MethodSource("singleFailures")
    void testCloseWithoutFlushable(final CloseMode mode, final Failure failure) throws IOException {
        final LifecycleAppendable output = new CloseableAppendable();
        output.closeFailure = failure.create();
        final CSVPrinter printer = new CSVPrinter(output, CSVFormat.DEFAULT.builder().setAutoFlush(mode.autoFlush).get());

        assertOutcome(output.closeFailure, () -> mode.close(printer));

        assertEquals(Collections.singletonList("close"), output.calls);
        if (output.closeFailure != null) {
            assertArrayEquals(new Throwable[0], output.closeFailure.getSuppressed());
        }
    }
}
