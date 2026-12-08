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
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.commons.csv.CleanupTestSupport.TestInputStream;
import org.junit.jupiter.api.Test;

/**
 * Tests the internal cleanup contract's null handling and preservation of existing failures.
 */
class CloseableUtilsTest {
    @Test
    void testCloseSuppressingNullFailureDoesNotClose() {
        final TestInputStream input = new TestInputStream("");
        assertThrows(NullPointerException.class, () -> CloseableUtils.closeSuppressing(input, null));
        assertEquals(0, input.closeCount);
    }

    @Test
    void testCloseSuppressingNullResource() {
        final IOException failure = new IOException("primary");
        CloseableUtils.closeSuppressing(null, failure);
        assertArrayEquals(new Throwable[0], failure.getSuppressed());
    }

    @Test
    void testUseNullActionDoesNotClose() {
        final TestInputStream input = new TestInputStream("");
        assertThrows(NullPointerException.class, () -> CloseableUtils.use(input, null));
        assertEquals(0, input.closeCount);
    }

    @Test
    void testUseNullResourceStillRunsAction() throws IOException {
        final AtomicInteger calls = new AtomicInteger();
        CloseableUtils.use(null, resource -> {
            assertNull(resource);
            calls.incrementAndGet();
        });
        assertEquals(1, calls.get());
        final IOException failure = new IOException("primary");
        assertSame(failure, assertThrows(IOException.class, () -> CloseableUtils.use(null, resource -> {
            assertNull(resource);
            throw failure;
        })));
        assertArrayEquals(new Throwable[0], failure.getSuppressed());
    }

    @Test
    void testUsePreservesExistingSuppressedFailures() {
        final TestInputStream input = new TestInputStream("");
        input.closeFailure = new AssertionError("close");
        final IOException primary = new IOException("primary");
        final IOException existing = new IOException("existing");
        primary.addSuppressed(existing);
        final AtomicInteger calls = new AtomicInteger();
        assertSame(primary, assertThrows(IOException.class, () -> CloseableUtils.use(input, resource -> {
            assertSame(input, resource);
            assertEquals(0, input.closeCount);
            calls.incrementAndGet();
            throw primary;
        })));
        assertEquals(1, calls.get());
        assertEquals(1, input.closeCount);
        assertArrayEquals(new Throwable[] {existing, input.closeFailure}, primary.getSuppressed());
    }
}
