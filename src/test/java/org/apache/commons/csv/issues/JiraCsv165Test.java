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
import java.io.StringWriter;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;
import org.apache.commons.csv.CSVRecord;
import org.junit.jupiter.api.Test;

/**
 * Tests <a href="https://issues.apache.org/jira/browse/CSV-165">CSV-165</a>: Empty record: unnecessary escaping with double quotes.
 */
class JiraCsv165Test {

    @Test
    void testRecordWithSeveralEmptyValuesIsNotQuoted() throws IOException {
        final CSVFormat format = CSVFormat.RFC4180;
        final String result = format.format("", "", "", "");
        assertEquals(",,,", result);
        // the unquoted form is still read back as one record with four empty values
        try (CSVParser parser = CSVParser.parse(result, format)) {
            final List<CSVRecord> records = parser.getRecords();
            assertEquals(1, records.size());
            assertEquals(Arrays.asList("", "", "", ""), records.get(0).toList());
        }
    }

    @Test
    void testRecordWithSingleEmptyValueStaysQuoted() throws IOException {
        final CSVFormat format = CSVFormat.DEFAULT;
        final String result = format.format("");
        // without the quotes the line would be empty and the parser would skip it
        assertEquals("\"\"", result);
        try (CSVParser parser = CSVParser.parse(result, format)) {
            assertEquals(1, parser.getRecords().size());
        }
    }

    @Test
    void testStreamRecordWithEmptyFirstValueIsNotQuoted() throws IOException {
        final StringWriter out = new StringWriter();
        try (CSVPrinter printer = new CSVPrinter(out, CSVFormat.DEFAULT)) {
            printer.printRecord(Stream.of("", "a"));
        }
        // same output as printRecord("", "a")
        assertEquals(",a\r\n", out.toString());
    }

    @Test
    void testStreamRecordWithSingleEmptyValueStaysQuoted() throws IOException {
        final StringWriter out = new StringWriter();
        try (CSVPrinter printer = new CSVPrinter(out, CSVFormat.DEFAULT)) {
            printer.printRecord(Stream.of(""));
        }
        assertEquals("\"\"\r\n", out.toString());
    }
}
