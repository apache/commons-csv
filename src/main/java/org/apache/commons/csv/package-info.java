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

/**
 * Reads and writes comma-separated values (CSV) in a variety of formats.
 *
 * <h2>Apache Commons CSV</h2>
 *
 * <p>
 * CSV files are widely used for exchanging data with legacy systems and for manual data imports.
 * <a href="https://datatracker.ietf.org/doc/html/rfc4180" target="_blank">RFC 4180</a> describes a common CSV format, but many dialects exist.
 * </p>
 *
 * <p>
 * Each record starts on a new line and contains a list of values. Records can have different numbers of values.
 * </p>
 * <pre>
 * csv    := record*
 * record := value*
 * </pre>
 *
 * <p>
 * The Commons CSV parser supports the following features.
 * </p>
 * <dl>
 *   <dt>Record separators</dt>
 *   <dd>The parser recognizes {@code \r}, {@code \n}, and {@code \r\n}.</dd>
 *
 *   <dt>Field delimiters</dt>
 *   <dd>The default delimiter is a comma ({@code ,}). You can configure a different delimiter.</dd>
 *
 *   <dt>Comments</dt>
 *   <dd>The parser recognizes a configured comment marker only at the start of a record. Inside a multiline quoted field, the marker is part of the value.</dd>
 *
 *   <dt>Encapsulator</dt>
 *   <dd>The quote character encloses complex values. The default is a double quote ({@code "}).</dd>
 *
 *   <dt>Simple values</dt>
 *   <dd>An unquoted value ends at the next unescaped delimiter or record separator. The parser can ignore surrounding whitespace.</dd>
 *
 *   <dt>Complex values</dt>
 *   <dd>Quoted values can contain delimiters and line breaks. Escape or double a quote character to include it in the value.</dd>
 *
 *   <dt>Empty lines</dt>
 *   <dd>The parser can skip empty lines or return a record with a single empty value.</dd>
 * </dl>
 *
 * <p>
 * You can customize a {@link CSVFormat} or use a predefined format such as {@link CSVFormat#DEFAULT} in the following example.
 * </p>
 *
 * <pre>
 * Reader in = new StringReader("a,b,c");
 * try (CSVParser parser = CSVFormat.DEFAULT.parse(in)) {
 *     for (CSVRecord record : parser) {
 *         for (String field : record) {
 *             System.out.print("\"" + field + "\", ");
 *         }
 *         System.out.println();
 *     }
 * }
 * </pre>
 */

package org.apache.commons.csv;
