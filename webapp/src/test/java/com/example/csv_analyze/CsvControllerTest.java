package com.example.csv_analyze;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.charset.StandardCharsets;
import java.util.List;

class CsvControllerTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new CsvController())
                .build();
    }

    // Test 1: Homepage returns HTTP 200
    @Test
    void homePageShouldReturnOk() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(view().name("index"));
    }

    // Test 2: Upload a valid CSV file
    @Test
    void uploadValidCsvShouldDisplayHeadersAndRows() throws Exception {

        String csv = "name,age,city\n"
                   + "Ali,22,Tunis\n"
                   + "Ahmed,25,Sfax\n";

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "data.csv",
                "text/csv",
                csv.getBytes(StandardCharsets.UTF_8)
        );

        mockMvc.perform(multipart("/upload").file(file))
                .andExpect(status().isOk())
                .andExpect(view().name("result"))
                .andExpect(model().attribute("headers",
                        List.of("name", "age", "city")))
                .andExpect(model().attribute("rows",
                        List.of(
                                List.of("Ali", "22", "Tunis"),
                                List.of("Ahmed", "25", "Sfax")
                        )))
                .andExpect(model().attribute("invalidRows", List.of()))
                .andExpect(model().attribute("emptyCells", 0));
    }

    // Test 3: Upload an empty CSV file
    @Test
    void uploadEmptyCsvShouldDisplayError() throws Exception {

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "empty.csv",
                "text/csv",
                new byte[0]
        );

        mockMvc.perform(multipart("/upload").file(file))
                .andExpect(status().isOk())
                .andExpect(view().name("index"))
                .andExpect(model().attributeExists("error"));
    }

    // Test 4: Inconsistent rows should be marked as invalid
    @Test
    void uploadCsvWithInconsistentRowsShouldMarkThemInvalid()
            throws Exception {

        String csv = "name,age,city\n"
                   + "Ali,22,Tunis\n"
                   + "Ahmed,25\n"
                   + "Sara,21,Sousse,Extra\n";

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "inconsistent.csv",
                "text/csv",
                csv.getBytes(StandardCharsets.UTF_8)
        );

        mockMvc.perform(multipart("/upload").file(file))
                .andExpect(status().isOk())
                .andExpect(view().name("result"))
                .andExpect(model().attribute("rows",
                        List.of(List.of("Ali", "22", "Tunis"))))
                .andExpect(model().attribute("invalidRows",
                        List.of(2L, 3L)));
    }

    // Test 5: Empty cells should be counted correctly
    @Test
    void uploadCsvWithEmptyCellsShouldCountThemCorrectly()
            throws Exception {

        String csv = "name,age,city\n"
                   + "Ali,,Tunis\n"
                   + ",25,Sfax\n"
                   + "Sara,21,\n";

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "empty-cells.csv",
                "text/csv",
                csv.getBytes(StandardCharsets.UTF_8)
        );

        mockMvc.perform(multipart("/upload").file(file))
                .andExpect(status().isOk())
                .andExpect(view().name("result"))
                .andExpect(model().attribute("emptyCells", 3));
    }

    // Test 6: Plain text file should not crash the application
    @Test
    void uploadPlainTextFileShouldNotCrash() throws Exception {

        String content = "This is not a CSV file";

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "document.txt",
                "text/plain",
                content.getBytes(StandardCharsets.UTF_8)
        );

        mockMvc.perform(multipart("/upload").file(file))
                .andExpect(status().isOk())
                .andExpect(view().name("result"));
    }
}