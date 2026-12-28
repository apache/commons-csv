package com.example.csv_analyze;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

@Controller
public class CsvController {

    @GetMapping("/")
    public String home() {
        return "index";
    }
   
    @PostMapping("/upload")
    public String upload(@RequestParam("file") MultipartFile file, Model model) {
        CSVFormat format = CSVFormat.DEFAULT.builder()
                .setHeader()
                .setSkipHeaderRecord(true)
                .get();

        List<String> headers;
        List<List<String>> rows = new ArrayList<>();
        List<Long> invalidRows = new ArrayList<>();
        int emptyCells = 0;
         if (file.isEmpty()) {
        model.addAttribute("error", "Please upload a non-empty CSV file.");
        return "index";
        }
        try (Reader reader = new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8);
             CSVParser parser = format.parse(reader)) {
            headers = parser.getHeaderNames();
            for (CSVRecord record : parser) {
                if (!record.isConsistent()) {
                    invalidRows.add(record.getRecordNumber());
                    continue;
                }
                rows.add(record.toList());
                for (String value : record) {
                    if (value.isBlank()) {
                        emptyCells++;
                    }
                }
            }
        } catch (IOException | UncheckedIOException | IllegalArgumentException e) {
            model.addAttribute("error", "Invalid CSV file: " + e.getMessage());
            return "index";
        }

        model.addAttribute("headers", headers);
        model.addAttribute("rows", rows);
        model.addAttribute("invalidRows", invalidRows);
        model.addAttribute("emptyCells", emptyCells);
        return "result";
    }
}