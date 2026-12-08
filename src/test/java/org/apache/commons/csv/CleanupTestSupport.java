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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Reader;
import java.io.StringReader;
import java.io.Writer;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessMode;
import java.nio.file.CopyOption;
import java.nio.file.DirectoryStream;
import java.nio.file.FileStore;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.FileAttributeView;
import java.nio.file.spi.FileSystemProvider;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import org.junit.jupiter.api.function.Executable;

/**
 * Tracking resources for cleanup tests, with no operating-system resources to leak on a failed assertion.
 */
final class CleanupTestSupport {

    /**
     * Failure categories exercised independently during an operation and its cleanup.
     */
    enum Failure {
        NONE(() -> null), IO(IOException::new), RUNTIME(IllegalStateException::new), ERROR(AssertionError::new),
        NO_SUPPRESSION(SuppressionDisabledException::new);

        private final Supplier<Throwable> supplier;

        Failure(final Supplier<Throwable> supplier) {
            this.supplier = supplier;
        }

        Throwable create() {
            return supplier.get();
        }
    }

    /**
     * A provider that observes acquisition and closure through the public file and path APIs.
     */
    static final class TrackingProvider extends FileSystemProvider {
        TestInputStream input = new TestInputStream("A,B\n1,2\n");
        final TestOutputStream output = new TestOutputStream();
        Throwable openFailure;
        int opens;
        final Path path;
        final File file;

        TrackingProvider() {
            final FileSystem delegate = FileSystems.getDefault();
            final FileSystem fileSystem = new FileSystem() {
                @Override
                public void close() {
                    /* No resources. */
                }
                @Override
                public Iterable<FileStore> getFileStores() {
                    return delegate.getFileStores();
                }
                @Override
                public Path getPath(final String first, final String... more) {
                    return delegate.getPath(first, more);
                }
                @Override
                public java.nio.file.PathMatcher getPathMatcher(final String syntaxAndPattern) {
                    return delegate.getPathMatcher(syntaxAndPattern);
                }
                @Override
                public Iterable<Path> getRootDirectories() {
                    return delegate.getRootDirectories();
                }
                @Override
                public String getSeparator() {
                    return delegate.getSeparator();
                }
                @Override
                public java.nio.file.attribute.UserPrincipalLookupService getUserPrincipalLookupService() {
                    return delegate.getUserPrincipalLookupService();
                }
                @Override
                public boolean isOpen() {
                    return true;
                }
                @Override
                public boolean isReadOnly() {
                    return false;
                }
                @Override
                public java.nio.file.WatchService newWatchService() {
                    throw new UnsupportedOperationException();
                }
                @Override
                public FileSystemProvider provider() {
                    return TrackingProvider.this;
                }
                @Override
                public Set<String> supportedFileAttributeViews() {
                    return delegate.supportedFileAttributeViews();
                }
            };
            final Path delegatePath = Paths.get("cleanup.csv");
            path = (Path) Proxy.newProxyInstance(Path.class.getClassLoader(), new Class<?>[] {Path.class}, (proxy, method, args) -> {
                if ("getFileSystem".equals(method.getName())) {
                    return fileSystem;
                }
                try {
                    return method.invoke(delegatePath, args);
                } catch (final InvocationTargetException e) {
                    throw e.getCause();
                }
            });
            file = new File("cleanup.csv") {
                private static final long serialVersionUID = 1L;

                @Override
                public Path toPath() {
                    return path;
                }
            };
        }

        @Override
        public InputStream newInputStream(final Path path, final OpenOption... options) throws IOException {
            opens++;
            throwFailure(openFailure);
            return input;
        }

        @Override
        public OutputStream newOutputStream(final Path path, final OpenOption... options) throws IOException {
            opens++;
            throwFailure(openFailure);
            return output;
        }

        URL url() throws IOException {
            return new URL("cleanup", null, -1, "input.csv", new URLStreamHandler() {
                @Override
                protected URLConnection openConnection(final URL url) {
                    return new URLConnection(url) {
                        @Override
                        public void connect() {
                            // No external connection.
                        }

                        @Override
                        public InputStream getInputStream() throws IOException {
                            return newInputStream(path);
                        }
                    };
                }
            });
        }

        @Override
        public void checkAccess(final Path path, final AccessMode... modes) {
            throw new UnsupportedOperationException();
        }
        @Override
        public void copy(final Path source, final Path target, final CopyOption... options) {
            throw new UnsupportedOperationException();
        }
        @Override
        public void createDirectory(final Path dir, final FileAttribute<?>... attrs) {
            throw new UnsupportedOperationException();
        }
        @Override
        public void delete(final Path path) {
            throw new UnsupportedOperationException();
        }
        @Override
        public <V extends FileAttributeView> V getFileAttributeView(final Path path, final Class<V> type, final LinkOption... options) {
            throw new UnsupportedOperationException();
        }
        @Override
        public FileStore getFileStore(final Path path) {
            throw new UnsupportedOperationException();
        }
        @Override
        public FileSystem getFileSystem(final URI uri) {
            throw new UnsupportedOperationException();
        }
        @Override
        public Path getPath(final URI uri) {
            throw new UnsupportedOperationException();
        }
        @Override
        public String getScheme() {
            return "cleanup";
        }
        @Override
        public boolean isHidden(final Path path) {
            throw new UnsupportedOperationException();
        }
        @Override
        public boolean isSameFile(final Path path, final Path path2) {
            throw new UnsupportedOperationException();
        }
        @Override
        public void move(final Path source, final Path target, final CopyOption... options) {
            throw new UnsupportedOperationException();
        }
        @Override
        public SeekableByteChannel newByteChannel(final Path path, final Set<? extends OpenOption> options, final FileAttribute<?>... attrs) {
            throw new UnsupportedOperationException();
        }
        @Override
        public DirectoryStream<Path> newDirectoryStream(final Path dir, final DirectoryStream.Filter<? super Path> filter) {
            throw new UnsupportedOperationException();
        }
        @Override
        public FileSystem newFileSystem(final URI uri, final Map<String, ?> env) {
            throw new UnsupportedOperationException();
        }
        @Override
        public <A extends BasicFileAttributes> A readAttributes(final Path path, final Class<A> type, final LinkOption... options) {
            throw new UnsupportedOperationException();
        }
        @Override
        public Map<String, Object> readAttributes(final Path path, final String attributes, final LinkOption... options) {
            throw new UnsupportedOperationException();
        }
        @Override
        public void setAttribute(final Path path, final String attribute, final Object value, final LinkOption... options) {
            throw new UnsupportedOperationException();
        }
    }

    /**
     * An input stream with observable reads and closes and independently injectable failures.
     */
    static final class TestInputStream extends InputStream {
        private final ByteArrayInputStream delegate;
        Throwable readFailure;
        Throwable closeFailure;
        int closeCount;
        int reads;
        int failAfterReads;
        int chunkSize = Integer.MAX_VALUE;

        TestInputStream(final String data) {
            this(data.getBytes(StandardCharsets.UTF_8));
        }

        TestInputStream(final byte[] data) {
            delegate = new ByteArrayInputStream(data);
        }

        @Override
        public void close() throws IOException {
            closeCount++;
            throwFailure(closeFailure);
        }

        @Override
        public int read() throws IOException {
            if (reads++ >= failAfterReads) {
                throwFailure(readFailure);
            }
            return delegate.read();
        }

        @Override
        public int read(final byte[] data, final int offset, final int length) throws IOException {
            if (reads++ >= failAfterReads) {
                throwFailure(readFailure);
            }
            return delegate.read(data, offset, Math.min(length, chunkSize));
        }
    }

    /**
     * An output stream with a one-time write failure and an independently injectable closing failure.
     */
    static final class TestOutputStream extends OutputStream {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        Throwable writeFailure;
        Throwable closeFailure;
        int closeCount;

        @Override
        public void close() throws IOException {
            closeCount++;
            throwFailure(closeFailure);
        }

        @Override
        public void write(final int value) throws IOException {
            final Throwable failure = writeFailure;
            writeFailure = null;
            throwFailure(failure);
            bytes.write(value);
        }
    }

    /**
     * A reader with independently injectable reading and closing failures.
     */
    static final class TestReader extends Reader {
        private final StringReader delegate;
        Throwable readFailure;
        Throwable closeFailure;
        int closeCount;

        TestReader(final String data) {
            delegate = new StringReader(data);
        }

        @Override
        public void close() throws IOException {
            closeCount++;
            throwFailure(closeFailure);
        }

        @Override
        public int read(final char[] data, final int offset, final int length) throws IOException {
            throwFailure(readFailure);
            return delegate.read(data, offset, length);
        }
    }

    /**
     * A writer with an observable close count and a persistent write failure after a configurable number of writes.
     */
    static final class TestWriter extends Writer {
        final StringBuilder text = new StringBuilder();
        Throwable writeFailure;
        int closeCount;
        int writes;
        int failAfterWrites;

        @Override
        public void close() {
            closeCount++;
        }

        @Override
        public void flush() {
            // No buffering.
        }

        @Override
        public void write(final char[] data, final int offset, final int length) throws IOException {
            if (writes++ >= failAfterWrites) {
                throwFailure(writeFailure);
            }
            text.append(data, offset, length);
        }
    }

    /**
     * A primary failure that cannot retain suppressed cleanup failures.
     */
    private static final class SuppressionDisabledException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        SuppressionDisabledException() {
            super("primary failure", null, false, true);
        }
    }

    static void assertOutcome(final Throwable expected, final Executable operation) {
        if (expected == null) {
            assertDoesNotThrow(operation);
        } else {
            assertSame(expected, assertThrows(expected.getClass(), operation));
        }
    }

    static void throwFailure(final Throwable failure) throws IOException {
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

    private CleanupTestSupport() {
        // No instances.
    }
}
