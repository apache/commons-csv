<!---
 Licensed to the Apache Software Foundation (ASF) under one or more
 contributor license agreements.  See the NOTICE file distributed with
 this work for additional information regarding copyright ownership.
 The ASF licenses this file to You under the Apache License, Version 2.0
 (the "License"); you may not use this file except in compliance with
 the License.  You may obtain a copy of the License at

      https://www.apache.org/licenses/LICENSE-2.0

 Unless required by applicable law or agreed to in writing, software
 distributed under the License is distributed on an "AS IS" BASIS,
 WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 See the License for the specific language governing permissions and
 limitations under the License.
-->

Apache Commons CSV Benchmark
===================

Apache Commons CSV includes a Java Microbenchmark Harness (JMH) for testing various implementations
of CSV processing.

Commons CSV parser
------------------

The `benchmark-parser` profile runs with dependencies from Maven Central. It runs two benchmarks.
`count` iterates over the records. `parse` also consumes each field length and record byte position.
One operation opens a parser, reads the dataset and closes the parser. Setup prepares the input
and checks the record count before timing. JMH writes results to `target/jmh-parser.json`.

```shell
# Run the default datasets with and without byte tracking.
mvn test -Pbenchmark-parser

# Check one dataset with a short run.
mvn test -Pbenchmark-parser -Dbenchmark="CSVParserBenchmark.parse -p dataset=cities -p trackBytes=false -f 1 -wi 1 -i 2"

# Compare input sources and report allocation with the GC profiler.
mvn test -Pbenchmark-parser -Dbenchmark="CSVParserBenchmark.parse -p dataset=mixed -p source=string,utf8,file -prof gc"

# Vary the position and frequency of escaped commas.
mvn test -Pbenchmark-parser -Dbenchmark="CSVParserBenchmark.parse -p dataset=escapeFirst,escapeLast,escapeSparse,denseEscape,longEscape -p trackBytes=false"
```

| Parameter | Default | Other values |
| --- | --- | --- |
| `dataset` | `cities,quoted` | `trim`, `nulls`, `escape`, `spaces`, `padded`, `escapeFirst`, `escapeLast`, `escapeSparse`, `denseEscape`, `longEscape`, `quoteEscape`, `full`, `small`, `short`, `wide`, `wideMultiline`, `variable`, `long`, `mixed`, `escaped` |
| `source` | `string` (StringReader) | `utf8`, `latin1`, `utf16` (in-memory bytes), `file` (temporary UTF-8 file) |
| `trackBytes` | `false,true` | Select either value to isolate one mode. |

The city datasets use the first 100,000 rows of the bundled city fixture including the header.
`trim` enables field trimming and `nulls` treats empty city fields as null.
`escape` enables backslash escaping on the city data and `spaces` enables ignoring surrounding spaces.
These inputs measure the cost of enabling the options when few fields need special handling.
`padded` adds surrounding spaces to synthetic fields. `escapeFirst` and `escapeLast` put an escaped comma
in the first or last field of each synthetic row. `escapeSparse` puts one in the first field of every tenth row.
`denseEscape` puts an escaped comma in all five fields of each row. `longEscape` places one after 1,024
characters in the first field of each of 4,096 rows. `quoteEscape` uses double quotes for both quoting
and escaping, with five quoted fields per row.
`quoted` wraps every field in quotes. `full` reads all 2,797,246 rows. `small` has one row, `wide`
has 5,000 rows of 256 fields each, and `wideMultiline` replaces the last field of each wide row
with a quoted field containing a CRLF. `long` has 256 rows with a 16,384-character field.
The other datasets have 100,000 rows each. They cover short fields, changing column counts,
multiline quoted Unicode data, and escaped multi-character delimiters.
The `latin1` source requires input representable in ISO-8859-1, which excludes `mixed`.
Byte tracking uses the source encoding and assumes UTF-8 for a StringReader.

Compare results on the same machine and JDK with the same heap and inputs. Divide the dataset's
row count by the time per operation in seconds for records per second. Divide `gc.alloc.rate.norm`
by the row count for allocated bytes per record.

Prerequisite for comparing implementations
-----------------------------------------

The Skife CSV implementation is not available in Maven Central and therefore must be manually
installed into the local Maven repository. Run the following script to download and install
the JAR file (~1MB).

```shell
./benchmark-prereq.sh
```

Benchmarks
-------------

Benchmark Name  | CSV Parser      | Description
--------------- | --------------- | -------------
read            | Java JDK        | Use BufferedReader to perform a line count
scan            | Java JDK        | Use Scanner to perform a line count
split           | Java JDK        | Use BufferedReader to split each line on a delimiter
parseCommonsCSV | commons-csv     | Use CSVFormat to split each line on a delimiter
parseGenJavaCSV | generation-java | Use CsvReader to split each line on a delimiter
parseJavaCSV    | java-csv        | Use CsvReader to split each line on a delimiter
parseOpenCSV    | open-csv        | Use CSVReader to split each line on a delimiter
parseSkifeCSV   | skife-csv       | Use CSVReader to split each line on a delimiter
parseSuperCSV   | super-csv       | Use CsvListReader to split each line on a delimiter

Running the Tests
-------------

```shell
# Run all benchmark tests
mvn test -Pbenchmark

# Run a specific benchmark test
mvn test -Pbenchmark -Dbenchmark=<name>

# Example of running basic "read" benchmark
mvn test -Pbenchmark -Dbenchmark=read
```

Performance Test
-------------

Apache Commons CSV includes a stand-alone performance test which only covers commons-csv.

```shell
# Run the performance test
mvn test -Dtest=PerformanceTest
```

> :warning: This performance test does not use JMH; it uses simple timing metrics.

Performance Test Harness
-------------

CSV offers a secondary performance test harness located at: `org.apache.commons.csv.PerformanceTest`
