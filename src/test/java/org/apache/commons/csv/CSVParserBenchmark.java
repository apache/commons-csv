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

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPInputStream;

import org.apache.commons.lang3.StringUtils;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

/**
 * Measures streaming parser throughput. See BENCHMARK.md for the complete set of parameters.
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(3)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 10, time = 1)
@State(Scope.Thread)
public class CSVParserBenchmark {

    /** Input dataset. */
    @Param({ "cities", "quoted" })
    public String dataset;

    /** Reader source. */
    @Param("string")
    public String source;

    /** Whether to track byte offsets in the source encoding. */
    @Param({ "false", "true" })
    public boolean trackBytes;

    private byte[] bytes;
    private Charset charset;
    private String data;
    private Path file;
    private CSVFormat format;

    /**
     * Counts records without accessing the fields.
     *
     * @return The record count.
     * @throws IOException If reading fails.
     */
    @Benchmark
    public int count() throws IOException {
        int count = 0;
        try (CSVParser parser = openParser()) {
            for (final CSVRecord ignored : parser) {
                count++;
            }
        }
        return count;
    }

    /**
     * Loads city rows with LF separators, optionally quoting each field in this seven-column fixture.
     *
     * @param rows Number of rows to load, including the header.
     * @throws IOException If the fixture is incomplete or reading fails.
     */
    private void loadCities(final int rows) throws IOException {
        final StringBuilder buffer = new StringBuilder();
        try (BufferedReader input = new BufferedReader(new InputStreamReader(
                new GZIPInputStream(CSVParserBenchmark.class.getResourceAsStream("perf/worldcitiespop.txt.gz")), StandardCharsets.ISO_8859_1))) {
            for (int i = 0; i < rows; i++) {
                final String line = input.readLine();
                if (line == null) {
                    throw new IOException("City fixture ended at row " + i);
                }
                if ("quoted".equals(dataset)) {
                    buffer.append('"').append(line.replace("\"", "\"\"").replace(",", "\",\"")).append('"');
                } else {
                    buffer.append(line);
                }
                buffer.append('\n');
            }
        }
        data = buffer.toString();
    }

    /**
     * Opens a fresh parser for each invocation.
     *
     * @return The parser for the selected input source.
     * @throws IOException If opening the input fails.
     */
    private CSVParser openParser() throws IOException {
        final Reader reader;
        switch (source) {
        case "string":
            reader = new StringReader(data);
            break;
        case "latin1":
        case "utf16":
        case "utf8":
            reader = new InputStreamReader(new ByteArrayInputStream(bytes), charset);
            break;
        case "file":
            reader = new InputStreamReader(Files.newInputStream(file), StandardCharsets.UTF_8);
            break;
        default:
            throw new IllegalArgumentException(source);
        }
        return CSVParser.builder().setReader(reader).setFormat(format).setCharset(charset).setTrackBytes(trackBytes).get();
    }

    /**
     * Consumes each field length and record byte offset.
     *
     * @return A checksum of the parsed values and positions.
     * @throws IOException If reading fails.
     */
    @Benchmark
    public long parse() throws IOException {
        long sum = 0;
        try (CSVParser parser = openParser()) {
            for (final CSVRecord record : parser) {
                for (int i = 0; i < record.size(); i++) {
                    final String value = record.get(i);
                    sum += value == null ? 0 : value.length();
                }
                sum += record.getBytePosition();
            }
        }
        return sum;
    }

    /**
     * Prepares the input and checks the number of records outside the measured iterations.
     *
     * @throws IOException If preparing or reading the input fails.
     */
    @Setup
    public void setUp() throws IOException {
        format = CSVFormat.DEFAULT;
        int rows = 100_000;
        switch (dataset) {
        case "full":
            rows = 2_797_246;
            loadCities(rows);
            break;
        case "cities":
        case "quoted":
            loadCities(rows);
            break;
        case "trim":
            format = format.builder().setTrim(true).get();
            loadCities(rows);
            break;
        case "nulls":
            format = format.builder().setNullString("").get();
            loadCities(rows);
            break;
        case "escape":
            format = format.builder().setEscape('\\').get();
            loadCities(rows);
            break;
        case "spaces":
            format = format.builder().setIgnoreSurroundingSpaces(true).get();
            loadCities(rows);
            break;
        case "padded":
            format = format.builder().setIgnoreSurroundingSpaces(true).get();
            data = StringUtils.repeat("  abc  ,  def ,  ghi  ,xyz  j  \n", rows);
            break;
        case "escapeFirst":
            format = format.builder().setEscape('\\').get();
            data = StringUtils.repeat("ab\\,cd,ef,gh,ij,kl\n", rows);
            break;
        case "escapeLast":
            format = format.builder().setEscape('\\').get();
            data = StringUtils.repeat("abc,def,ghi,xyz,j\\,k\n", rows);
            break;
        case "escapeSparse":
            format = format.builder().setEscape('\\').get();
            data = StringUtils.repeat(StringUtils.repeat("abc,def,ghi,xyz,jk\n", 9) + "ab\\,cd,ef,gh,ij,kl\n", rows / 10);
            break;
        case "quoteEscape":
            format = format.builder().setEscape('"').get();
            data = StringUtils.repeat("\"abc\",\"def\",\"ghi\",\"jkl\",\"xyz\"\n", rows);
            break;
        case "denseEscape":
            format = format.builder().setEscape('!').get();
            data = StringUtils.repeat("a!,b,c!,d,e!,f,g!,h,i!,j\n", rows);
            break;
        case "longEscape":
            format = format.builder().setEscape('!').get();
            rows = 4_096;
            data = StringUtils.repeat(StringUtils.repeat('x', 1_024) + "!,x,end\n", rows);
            break;
        case "small":
            rows = 1;
            data = "a,b,c";
            break;
        case "short":
            data = StringUtils.repeat("1,2,,4\n", rows);
            break;
        case "wide":
            rows = 5_000;
            data = StringUtils.repeat(StringUtils.repeat("abc,", 255) + "end\n", rows);
            break;
        case "wideMultiline":
            rows = 5_000;
            data = StringUtils.repeat(StringUtils.repeat("abc,", 255) + "\"one\r\ntwo\"\n", rows);
            break;
        case "variable":
            data = StringUtils.repeat("1,2\n3,4,5,6,7,8,9\n", rows / 2);
            break;
        case "long":
            rows = 256;
            data = StringUtils.repeat(StringUtils.repeat('x', 16384) + ",end\n", rows);
            break;
        case "mixed":
            format = format.builder().setIgnoreSurroundingSpaces(true).get();
            data = StringUtils.repeat(" a ,\"b,c\",\"d\"\"e\",\"f\r\ng\",,東京😀\r\n", rows);
            break;
        case "escaped":
            format = format.builder().setEscape('\\').setDelimiter("||").get();
            data = StringUtils.repeat("a||b\\|\\|c||d\\ne||f\n", rows);
            break;
        default:
            throw new IllegalArgumentException(dataset);
        }
        charset = StandardCharsets.UTF_8;
        if ("latin1".equals(source)) {
            charset = StandardCharsets.ISO_8859_1;
            if (!charset.newEncoder().canEncode(data)) {
                throw new IllegalArgumentException("Dataset cannot be encoded as Latin-1: " + dataset);
            }
            bytes = data.getBytes(charset);
        } else if ("utf16".equals(source)) {
            charset = StandardCharsets.UTF_16;
            bytes = data.getBytes(charset);
        } else if ("utf8".equals(source)) {
            bytes = data.getBytes(charset);
        } else if ("file".equals(source)) {
            file = Files.createTempFile("commons-csv-benchmark", ".csv");
            Files.write(file, data.getBytes(StandardCharsets.UTF_8));
        }
        if (count() != rows) {
            throw new IllegalStateException("Unexpected record count for " + dataset);
        }
    }

    /**
     * Removes the file input after the trial.
     *
     * @throws IOException If deleting the file fails.
     */
    @TearDown
    public void tearDown() throws IOException {
        if (file != null) {
            Files.deleteIfExists(file);
        }
    }
}
