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

import java.io.Closeable;
import java.io.IOException;
import java.util.Objects;

import org.apache.commons.io.IOUtils;
import org.apache.commons.io.function.IOConsumer;

/**
 * Internal cleanup operations that preserve the original failure.
 */
final class CloseableUtils {

    /**
     * Attempts to close a resource, suppressing a distinct closing failure on the original failure.
     *
     * <p>
     * Handles I/O exceptions, runtime exceptions, and errors. Self-suppression is avoided, and disabled suppression is respected.
     * The original failure is not thrown by this method.
     * </p>
     *
     * @param closeable the resource, may be null.
     * @param failure the original failure, must not be null.
     */
    static void closeSuppressing(final Closeable closeable, final Throwable failure) {
        // TODO After upgrading to Commons IO 2.23.0, delegate to the corrected IOUtils.closeQuietlySuppress(closeable, failure).
        Objects.requireNonNull(failure, "failure");
        try {
            IOUtils.close(closeable);
        } catch (final IOException | RuntimeException | Error closeFailure) {
            if (closeFailure != failure) {
                failure.addSuppressed(closeFailure);
            }
        }
    }

    /**
     * Uses a resource and then closes it, preserving an action failure if closing also fails.
     *
     * <p>
     * The action receives the resource even when it is null. A successful action is followed by a normal close, whose failure is propagated unchanged.
     * After an I/O exception, runtime exception, or error from the action, closing is attempted and the original failure is rethrown unchanged.
     * A distinct closing failure is suppressed unless suppression is disabled.
     * </p>
     *
     * @param <T> the resource type.
     * @param closeable the resource, may be null.
     * @param action the operation, must not be null.
     * @throws IOException if the action or closing throws an I/O exception that is not suppressed.
     */
    static <T extends Closeable> void use(final T closeable, final IOConsumer<? super T> action) throws IOException {
        Objects.requireNonNull(action, "action");
        // TODO With Commons IO 2.23.0, replace this try/catch with org.apache.commons.io.function.IORunnable.run():
        // IORunnable.run(() -> action.accept(closeable), failure -> IOUtils.close(closeable));
        // Retain the action null check above and the normal close below; the handler only runs when the action fails.
        try {
            action.accept(closeable);
        } catch (final IOException | RuntimeException | Error failure) {
            closeSuppressing(closeable, failure);
            throw failure;
        }
        IOUtils.close(closeable);
    }

    /**
     * Prevents instantiation.
     */
    private CloseableUtils() {
        // No instances.
    }
}
