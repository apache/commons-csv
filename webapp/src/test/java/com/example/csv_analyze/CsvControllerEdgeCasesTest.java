package com.example.csv_analyze;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

class CsvControllerEdgeCasesTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new CsvController())
                .build();
    }

    private MockMultipartFile csvFile(String content) {
        return new MockMultipartFile(
                "file",
                "test.csv",
                "text/csv",
                content.getBytes(StandardCharsets.UTF_8)
        );
    }

    @Test
    void shouldHandleCsvContainingOnlyHeaders() throws Exception {
        MockMultipartFile file = csvFile("name,age,email\n");

        mockMvc.perform(multipart("/upload").file(file))
                .andExpect(status().isOk())
                .andExpect(view().name("result"))
                .andExpect(model().attribute("headers",
                        List.of("name", "age", "email")))
                .andExpect(model().attribute("rows", List.of()));
    }

    @Test
    void shouldHandleSingleDataRow() throws Exception {
        MockMultipartFile file = csvFile(
                "name,age\nAyoub,25\n"
        );

        mockMvc.perform(multipart("/upload").file(file))
                .andExpect(status().isOk())
                .andExpect(view().name("result"))
                .andExpect(model().attribute("headers",
                        List.of("name", "age")))
                .andExpect(model().attribute("rows",
                        List.of(List.of("Ayoub", "25"))));
    }

    @Test
    void shouldHandleQuotedValuesContainingCommas() throws Exception {
        MockMultipartFile file = csvFile(
                "name,city\n\"John Doe\",\"New York, USA\"\n"
        );

        mockMvc.perform(multipart("/upload").file(file))
                .andExpect(status().isOk())
                .andExpect(view().name("result"))
                .andExpect(model().attribute("headers",
                        List.of("name", "city")))
                .andExpect(model().attribute("rows",
                        List.of(List.of("John Doe", "New York, USA"))));
    }

    @Test
    void shouldHandleUnicodeAndArabicCharacters() throws Exception {
        MockMultipartFile file = csvFile(
                "name,city\nمحمد,تونس\nAyoub,Salerno\n"
        );

        mockMvc.perform(multipart("/upload").file(file))
                .andExpect(status().isOk())
                .andExpect(view().name("result"))
                .andExpect(model().attribute("rows",
                        List.of(
                                List.of("محمد", "تونس"),
                                List.of("Ayoub", "Salerno")
                        )));
    }

    @Test
    void shouldHandleEmptyCells() throws Exception {
        MockMultipartFile file = csvFile(
                "name,age,email\nAyoub,,ayoub@example.com\n"
        );

        mockMvc.perform(multipart("/upload").file(file))
                .andExpect(status().isOk())
                .andExpect(view().name("result"))
                .andExpect(model().attribute("headers",
                        List.of("name", "age", "email")))
                .andExpect(model().attribute("rows",
                        List.of(List.of(
                                "Ayoub", "", "ayoub@example.com"
                        ))));
    }

    @Test
    void shouldHandleMultipleRowsAndRecords() throws Exception {
        MockMultipartFile file = csvFile(
                "id,name\n1,Ayoub\n2,Mahmoud\n3,Ahmed\n"
        );

        mockMvc.perform(multipart("/upload").file(file))
                .andExpect(status().isOk())
                .andExpect(view().name("result"))
                .andExpect(model().attribute("headers",
                        List.of("id", "name")))
                .andExpect(model().attribute("rows",
                        List.of(
                                List.of("1", "Ayoub"),
                                List.of("2", "Mahmoud"),
                                List.of("3", "Ahmed")
                        )));
    }
}