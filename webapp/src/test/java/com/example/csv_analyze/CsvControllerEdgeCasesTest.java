package com.example.csv_analyze;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.hamcrest.Matchers.hasSize;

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
@Test
    void allRowsInvalidShouldGiveNoValidRows() throws Exception {
        mockMvc.perform(multipart("/upload").file(csvFile("a,b,c\n1,2\n3,4\n")))
                .andExpect(status().isOk())
                .andExpect(view().name("result"))
                .andExpect(model().attribute("rows", List.of()))
                .andExpect(model().attribute("invalidRows", List.of(1L, 2L)));
    }

    @Test
    void rowOfOnlyEmptyCellsShouldCountEachCell() throws Exception {
        mockMvc.perform(multipart("/upload").file(csvFile("a,b\n,\n")))
                .andExpect(status().isOk())
                .andExpect(view().name("result"))
                .andExpect(model().attribute("emptyCells", 2));
    }

    @Test
    void headersOnlyShouldHaveNoInvalidRowsAndNoEmptyCells() throws Exception {
        mockMvc.perform(multipart("/upload").file(csvFile("a,b,c\n")))
                .andExpect(status().isOk())
                .andExpect(view().name("result"))
                .andExpect(model().attribute("invalidRows", List.of()))
                .andExpect(model().attribute("emptyCells", 0));
    }

    @Test
    void windowsLineEndingsShouldBeParsed() throws Exception {
        mockMvc.perform(multipart("/upload").file(csvFile("name,age\r\nAli,22\r\n")))
                .andExpect(status().isOk())
                .andExpect(view().name("result"))
                .andExpect(model().attribute("rows", List.of(List.of("Ali", "22"))));
    }

    @Test
    void newlineInsideQuotedCellShouldBeKept() throws Exception {
        mockMvc.perform(multipart("/upload")
                        .file(csvFile("name,note\nAli,\"line1\nline2\"\n")))
                .andExpect(status().isOk())
                .andExpect(view().name("result"))
                .andExpect(model().attribute("rows",
                        List.of(List.of("Ali", "line1\nline2"))));
    }

    @Test
    void largeFileWith1000RowsShouldBeParsed() throws Exception {
        StringBuilder sb = new StringBuilder("id,name\n");
        for (int i = 0; i < 1000; i++) {
            sb.append(i).append(",user").append(i).append('\n');
        }
        mockMvc.perform(multipart("/upload").file(csvFile(sb.toString())))
                .andExpect(status().isOk())
                .andExpect(view().name("result"))
                .andExpect(model().attribute("rows", hasSize(1000)))
                .andExpect(model().attribute("invalidRows", List.of()));
    }

    @Test
    void singleColumnCsvShouldBeParsed() throws Exception {
        mockMvc.perform(multipart("/upload").file(csvFile("name\nAli\nSara\n")))
                .andExpect(status().isOk())
                .andExpect(view().name("result"))
                .andExpect(model().attribute("headers", List.of("name")))
                .andExpect(model().attribute("rows",
                        List.of(List.of("Ali"), List.of("Sara"))));
    }

    @Test
    void escapedDoubleQuotesShouldBeUnescaped() throws Exception {
        mockMvc.perform(multipart("/upload")
                        .file(csvFile("name,quote\nAli,\"He said \"\"hi\"\"\"\n")))
                .andExpect(status().isOk())
                .andExpect(view().name("result"))
                .andExpect(model().attribute("rows",
                        List.of(List.of("Ali", "He said \"hi\""))));
    }

    @Test
    void validRowAfterInvalidRowShouldStillBeKept() throws Exception {
        mockMvc.perform(multipart("/upload").file(csvFile("a,b\n1\n2,3\n")))
                .andExpect(status().isOk())
                .andExpect(view().name("result"))
                .andExpect(model().attribute("rows", List.of(List.of("2", "3"))))
                .andExpect(model().attribute("invalidRows", List.of(1L)));
    }

    @Test
    void leadingZerosShouldBePreserved() throws Exception {
        mockMvc.perform(multipart("/upload").file(csvFile("id,zip\n007,00123\n")))
                .andExpect(status().isOk())
                .andExpect(view().name("result"))
                .andExpect(model().attribute("rows",
                        List.of(List.of("007", "00123"))));
    }

    @Test
    void htmlContentShouldBeKeptAsPlainText() throws Exception {
        mockMvc.perform(multipart("/upload")
                        .file(csvFile("name\n<script>alert(1)</script>\n")))
                .andExpect(status().isOk())
                .andExpect(view().name("result"))
                .andExpect(model().attribute("rows",
                        List.of(List.of("<script>alert(1)</script>"))));
    }

    @Test
    void lastRowWithoutTrailingNewlineShouldBeParsed() throws Exception {
        mockMvc.perform(multipart("/upload").file(csvFile("a,b\n1,2")))
                .andExpect(status().isOk())
                .andExpect(view().name("result"))
                .andExpect(model().attribute("rows", List.of(List.of("1", "2"))));
    }
}