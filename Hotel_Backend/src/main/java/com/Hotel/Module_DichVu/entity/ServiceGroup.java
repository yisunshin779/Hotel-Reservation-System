package com.Hotel.Module_DichVu.entity;

import java.text.Normalizer;
import java.util.Locale;

/** Canonical groups used by UC26; legacy display categories are mapped at the boundary. */
public enum ServiceGroup {
    FOOD_AND_BEVERAGE, LAUNDRY, MINIBAR, TRANSPORTATION, OTHER;

    public static ServiceGroup parse(String value) {
        if (value == null || value.isBlank()) return null;
        String key = Normalizer.normalize(value.strip(), Normalizer.Form.NFKC).toUpperCase(Locale.ROOT);
        return switch (key) {
            case "FOOD_AND_BEVERAGE", "FOOD", "ĂN UỐNG", "AN UONG" -> FOOD_AND_BEVERAGE;
            case "LAUNDRY", "GIẶT ỦI", "GIAT UI" -> LAUNDRY;
            case "MINIBAR", "MINI BAR" -> MINIBAR;
            case "TRANSPORTATION", "TRANSPORT", "ĐƯA ĐÓN", "DUA DON" -> TRANSPORTATION;
            case "OTHER", "KHÁC", "KHAC" -> OTHER;
            default -> null;
        };
    }
}
