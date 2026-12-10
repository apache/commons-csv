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

package org.apache.commons.csv.issues;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.junit.jupiter.api.Test;

/**
 * Tests <a href="https://issues.apache.org/jira/browse/CSV-165">CSV-165</a>: Empty record: unnecessary escaping with double quotes.
 */
class JiraCsv165Test {

    @Test
    void testRecordWithSeveralEmptyValuesIsNotQuoted() {
        // Arrange
        final CSVFormat format = CSVFormat.RFC4180;
        // Act
        final String result = format.format("", "", "", "");
        // Assert
        assertEquals(",,,", result);
    }

    @Test
    void testRecordWithSingleEmptyValueStaysQuoted() throws IOException {
        // Arrange
        final CSVFormat format = CSVFormat.DEFAULT;
        // Act
        final String result = format.format("");
        // Assert: without the quotes the line would be empty and the parser would skip it.
        assertEquals("\"\"", result);
        try (CSVParser parser = CSVParser.parse(result, format)) {
            assertEquals(1, parser.getRecords().size());
        }
    }
}
