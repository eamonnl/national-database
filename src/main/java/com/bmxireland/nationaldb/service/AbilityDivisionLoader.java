package com.bmxireland.nationaldb.service;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Loads an ability-based division spreadsheet and returns a name → division-code lookup map.
 *
 * <p>Division codes are mapped to display names using the "Division Names" sheet
 * (column 0 — code, column 1 — name; no header row), so new divisions only need adding
 * to the spreadsheet.</p>
 *
 * <p>The spreadsheet must contain a "Riders" sheet (sheet index 1) with:
 * <ul>
 *   <li>Column 0 — rider name (first and last concatenated)</li>
 *   <li>Column 5 — division code (e.g. D1, D3, M1)</li>
 * </ul>
 * Row 0 is treated as the header row and skipped.</p>
 */
@Service
public class AbilityDivisionLoader {

    private static final Logger log = LoggerFactory.getLogger(AbilityDivisionLoader.class);

    private static final int SHEET_INDEX   = 1;
    private static final int COL_NAME      = 0;
    private static final int COL_DIVISION  = 5;

    private static final String NAMES_SHEET    = "Division Names";
    private static final int COL_CODE          = 0;
    private static final int COL_DIVISION_NAME = 1;

    /** Rider lookup plus the division code → display name map from the same workbook. */
    public record AbilityDivisions(Map<String, String> riderDivisions, Map<String, String> divisionNames) {}

    private final DatabaseService databaseService;

    public AbilityDivisionLoader(DatabaseService databaseService) {
        this.databaseService = databaseService;
    }

    /**
     * Reads the division spreadsheet and returns a map of normalized rider name →
     * division code.
     *
     * <p>Names are normalized by stripping all non-alphanumeric characters and
     * converting to uppercase, so "ReubenBYRNE" and "Reuben Byrne" both produce
     * "REUBENBYRNE". Rows with a blank name or division are skipped.</p>
     *
     * @param filePath path to the ability-based division xlsx file
     * @return map of normalized name to division code (e.g. "D3")
     * @throws IOException if the file cannot be read
     */
    public Map<String, String> loadDivisionMap(String filePath) throws IOException {
        return loadDivisions(filePath).riderDivisions();
    }

    /** Reads both the rider → division-code map and the division code → name map. */
    public AbilityDivisions loadDivisions(String filePath) throws IOException {
        File file = new File(filePath);
        if (!file.exists()) {
            throw new FileNotFoundException("Division file not found: " + file.getAbsolutePath());
        }

        log.info("Loading ability-based division file from: {}", file.getAbsolutePath());

        Map<String, String> map = new LinkedHashMap<>();
        Map<String, String> names = new LinkedHashMap<>();
        try (FileInputStream fis = new FileInputStream(file);
             Workbook wb = new XSSFWorkbook(fis)) {

            if (wb.getNumberOfSheets() <= SHEET_INDEX) {
                throw new IOException("Division file has no Riders sheet (expected sheet at index " + SHEET_INDEX + ")");
            }

            Sheet sheet = wb.getSheetAt(SHEET_INDEX);
            for (int r = 1; r <= sheet.getLastRowNum(); r++) {
                Row row = sheet.getRow(r);
                if (row == null) continue;

                String name     = databaseService.getCellStringValue(row.getCell(COL_NAME));
                String division = databaseService.getCellStringValue(row.getCell(COL_DIVISION));

                if (name == null || name.isBlank() || division == null || division.isBlank()) continue;

                String key = normalizeName(name);
                map.put(key, division.trim());
                log.debug("Division map: {} → {}", key, division.trim());
            }

            Sheet namesSheet = wb.getSheet(NAMES_SHEET);
            if (namesSheet == null) {
                throw new IOException("Division file has no \"" + NAMES_SHEET + "\" sheet");
            }
            for (int r = 0; r <= namesSheet.getLastRowNum(); r++) {
                Row row = namesSheet.getRow(r);
                if (row == null) continue;
                String code = databaseService.getCellStringValue(row.getCell(COL_CODE));
                String name = databaseService.getCellStringValue(row.getCell(COL_DIVISION_NAME));
                if (code == null || code.isBlank() || name == null || name.isBlank()) continue;
                names.put(code.trim().toUpperCase(), name.trim());
            }
        }

        log.info("Loaded {} riders and {} division names from division file", map.size(), names.size());
        return new AbilityDivisions(map, names);
    }

    /** Strips all non-alphanumeric characters and uppercases — used as the map key. */
    static String normalizeName(String raw) {
        if (raw == null) return "";
        return raw.replaceAll("[^A-Za-z0-9]", "").toUpperCase();
    }
}
