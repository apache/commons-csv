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

import java.io.Serializable;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * A CSV record parsed from a CSV file.
 *
 * <p>
 * Note: Support for {@link Serializable} is scheduled to be removed in version 2.0.
 * In version 1.8 the mapping between the column header and the column index was
 * removed from the serialized state. The class maintains serialization compatibility
 * with versions pre-1.8 for the record values; these must be accessed by index
 * following deserialization. There will be a loss of any functionally linked to the header
 * mapping when transferring serialized forms pre-1.8 to 1.8 and vice versa.
 * </p>
 */
public final class CSVRecord implements Serializable, Iterable<String> {

    /**
     * The serialization version identifier.
     */
    private static final long serialVersionUID = 1L;

    /**
     * The start position of this record as a character position in the source stream. This may or may not correspond to the byte position depending on the
     * character set.
     */
    private final long characterPosition;

    /**
     * The starting position of this record in the source stream, measured in bytes.
     */
    private final long bytePosition;

    /** The accumulated comments (if any). */
    private final String comment;

    /** The record number. */
    private final long recordNumber;

    /** The values of the record. */
    private final String[] values;

    /** The parser that originates this record. This is not serialized. */
    private final transient CSVParser parser;

    /**
     * Creates a record from the fields read by the parser.
     *
     * @param parser The originating parser.
     * @param values The field values, or {@code null} for an empty record.
     * @param comment The preceding comments, or {@code null} if there are none.
     * @param recordNumber The number assigned to this record.
     * @param characterPosition The starting character position in the input.
     * @param bytePosition The starting byte position in the input.
     */
    CSVRecord(final CSVParser parser, final String[] values,  final String comment, final long recordNumber,
            final long characterPosition, final long bytePosition) {
        this.recordNumber = recordNumber;
        this.values = values != null ? values : Constants.EMPTY_STRING_ARRAY;
        this.parser = parser;
        this.comment = comment;
        this.characterPosition = characterPosition;
        this.bytePosition = bytePosition;
    }

    /**
     * Gets a value by {@link Enum}.
     *
     * @param e
     *            an enum
     * @return The String at the given enum String
     * @throws IllegalStateException
     *             if no header mapping was provided.
     * @throws IllegalArgumentException
     *             if the enum name is not mapped or if the record is inconsistent.
     */
    public String get(final Enum<?> e) {
        return get(e == null ? null : e.name());
    }

    /**
     * Gets a value by index.
     *
     * @param i
     *            a column index (0-based)
     * @return The String at the given index
     * @throws ArrayIndexOutOfBoundsException if the index is out of bounds.
     */
    public String get(final int i) {
        return values[i];
    }

    /**
     * Gets a value by name. If multiple instances of the header name exists, only the last occurrence is returned.
     *
     * <p>
     * Note: This requires a field mapping obtained from the original parser.
     * A check using {@link #isMapped(String)} should be used to determine if a
     * mapping exists from the provided {@code name} to a field index. In this case an
     * exception will only be thrown if the record does not contain a field corresponding
     * to the mapping, that is the record length is not consistent with the mapping size.
     * </p>
     *
     * @param name
     *            the name of the column to be retrieved.
     * @return The column value, maybe null depending on {@link CSVFormat#getNullString()}.
     * @throws IllegalStateException
     *             if no header mapping was provided.
     * @throws IllegalArgumentException
     *             if {@code name} is not mapped or if the record is inconsistent.
     * @see #isMapped(String)
     * @see #isConsistent()
     * @see #getParser()
     * @see CSVFormat.Builder#setNullString(String)
     */
    public String get(final String name) {
        final Map<String, Integer> headerMap = getHeaderMapRaw();
        if (headerMap == null) {
            throw new IllegalStateException("No header mapping was specified, the record values can't be accessed by name");
        }
        final Integer index = name == null ? null : headerMap.get(name);
        if (index == null) {
            throw new IllegalArgumentException(String.format("Mapping for %s not found, expected one of %s", name, headerMap.keySet()));
        }
        try {
            return values[index.intValue()]; // Explicit unboxing is intentional
        } catch (final ArrayIndexOutOfBoundsException e) {
            // Explicit boxing is intentional
            throw new IllegalArgumentException(
                    String.format("Index for header '%s' is %d but CSVRecord only has %d values!", name, index, Integer.valueOf(values.length)));
        }
    }

    /**
     * Gets the starting position of this record in the source stream, measured in bytes.
     *
     * @return The byte position of this record in the source stream.
     * @since 1.13.0
     */
    public long getBytePosition() {
        return bytePosition;
    }

    /**
     * Gets the start position of this record as a character position in the source stream. This may or may not
     * correspond to the byte position depending on the character set.
     *
     * @return The position of this record in the source stream.
     */
    public long getCharacterPosition() {
        return characterPosition;
    }

    /**
     * Gets the comment for this record, if any.
     * Note that comments are attached to the following record.
     * If there is no following record (that is, the comment is at EOF),
     * then the comment will be ignored.
     *
     * @return The comment for this record, or null if no comment for this record is available.
     */
    public String getComment() {
        return comment;
    }

    /**
     * Gets the parser's header map without copying it.
     *
     * @return The header map, or {@code null} if the parser or header map is unavailable.
     */
    private Map<String, Integer> getHeaderMapRaw() {
        return parser == null ? null : parser.getHeaderMapRaw();
    }

    /**
     * Gets the parser.
     *
     * <p>
     * Note: The parser is not part of the serialized state of the record. A null check
     * should be used when the record may have originated from a serialized form.
     * </p>
     *
     * @return The parser.
     * @since 1.7
     */
    public CSVParser getParser() {
        return parser;
    }

    /**
     * Gets the number of this record in the parsed CSV file.
     *
     * <p>
     * <strong>Note:</strong> If your CSV input has multi-line values, the returned number does not correspond to
     * the current line number of the parser that created this record.
     * </p>
     *
     * @return The number of this record.
     * @see CSVParser#getCurrentLineNumber()
     */
    public long getRecordNumber() {
        return recordNumber;
    }

    /**
     * Tests whether this record has a comment, false otherwise.
     * Note that comments are attached to the following record.
     * If there is no following record (that is, the comment is at EOF),
     * then the comment will be ignored.
     *
     * @return true if this record has a comment, false otherwise.
     * @since 1.3
     */
    public boolean hasComment() {
        return comment != null;
    }

    /**
     * Tests whether the number of values matches the number of header columns.
     *
     * <p>
     * All header columns are counted, including those with duplicate, empty, or null names. Some programs can export files that fail this test but still
     * produce parsable files.
     * </p>
     *
     * <p>
     * This method returns {@code true} if no header is defined or if this record has been deserialized and no longer has access to its parser.
     * </p>
     *
     * @return {@code true} if the counts match or header information is unavailable, {@code false} otherwise.
     */
    public boolean isConsistent() {
        // Compare with the header column count, not the header map size: duplicate or null header names allowed by
        // DuplicateHeaderMode or allowMissingColumnNames share or lack a map entry.
        return getHeaderMapRaw() == null || parser.getHeaderCount() == values.length;
    }

    /**
     * Tests whether a given column is mapped, that is, its name has been defined to the parser.
     *
     * @param name
     *            the name of the column to be retrieved.
     * @return whether a given column is mapped.
     */
    public boolean isMapped(final String name) {
        final Map<String, Integer> headerMap = getHeaderMapRaw();
        return name != null && headerMap != null && headerMap.containsKey(name);
    }

    /**
     * Tests whether this record contains a field at the given index.
     *
     * <p>
     * This method returns {@code true} even if the field value is {@code null}. To test for a non-null value, use {@code isSet(index) && get(index) != null}.
     * </p>
     *
     * @param index The zero-based column index.
     * @return {@code true} if the index is within the bounds of this record, {@code false} otherwise.
     * @see CSVFormat#getNullString()
     */
    public boolean isSet(final int index) {
        return 0 <= index && index < values.length;
    }

    /**
     * Tests whether the given column name maps to a field in this record.
     *
     * <p>
     * A column name can be {@linkplain #isMapped(String) mapped} even if this record is too short to contain the field.
     * If the field is present, this method returns {@code true} even if its value is {@code null}. To test for a non-null value, use
     * {@code isSet(name) && get(name) != null}.
     * </p>
     *
     * @param name The column name.
     * @return {@code true} if the name is mapped and the field is present, {@code false} otherwise.
     * @see CSVFormat#getNullString()
     */
    public boolean isSet(final String name) {
        return isMapped(name) && getHeaderMapRaw().get(name).intValue() < values.length; // Explicit unboxing is intentional
    }

    /**
     * Returns an iterator over the values of this record.
     *
     * @return An iterator over the values of this record.
     */
    @Override
    public Iterator<String> iterator() {
        return toList().iterator();
    }

    /**
     * Puts the mapped values of this record into the given map using header names as keys.
     *
     * <p>
     * If no header mapping is available, the given map is returned unchanged.
     * </p>
     *
     * @param <M> The map type.
     * @param map The map to populate.
     * @return The given map.
     * @throws NullPointerException if the map is null.
     * @since 1.9.0
     */
    public <M extends Map<String, String>> M putIn(final M map) {
        Objects.requireNonNull(map, "map");
        final Map<String, Integer> headerMap = getHeaderMapRaw();
        if (headerMap == null) {
            return map;
        }
        headerMap.forEach((key, value) -> {
            if (value < values.length) {
                map.put(key, values[value]);
            }
        });
        return map;
    }

    /**
     * Returns the number of values in this record.
     *
     * @return The number of values.
     */
    public int size() {
        return values.length;
    }

    /**
     * Returns a sequential ordered stream whose elements are the values.
     *
     * @return The new stream.
     * @since 1.9.0
     */
    public Stream<String> stream() {
        return Stream.of(values);
    }

    /**
     * Converts the values to a new List.
     * <p>
     * Editing the list does not update this instance.
     * </p>
     *
     * @return A new List
     * @since 1.9.0
     */
    public List<String> toList() {
        return stream().collect(Collectors.toList());
    }

    /**
     * Copies this record into a new Map of header name to record value. If multiple instances of a header name exist,
     * then only the last occurrence is mapped.
     *
     * <p>
     * Editing the map does not update this instance.
     * </p>
     *
     * @return A new Map. The map is empty if the record has no headers.
     */
    public Map<String, String> toMap() {
        return putIn(new LinkedHashMap<>(values.length));
    }

    /**
     * Returns a string representation of the contents of this record. The result is constructed by comment, mapping,
     * recordNumber and by passing the internal values array to {@link Arrays#toString(Object[])}.
     *
     * @return A String representation of this record.
     */
    @Override
    public String toString() {
        return "CSVRecord [comment='" + comment + "', recordNumber=" + recordNumber + ", values=" + Arrays.toString(values) + "]";
    }

    /**
     * Gets the values for this record. This is <strong>not</strong> a copy.
     *
     * @return The values for this record, never null.
     * @since 1.10.0
     */
    public String[] values() {
        return values;
    }

}
