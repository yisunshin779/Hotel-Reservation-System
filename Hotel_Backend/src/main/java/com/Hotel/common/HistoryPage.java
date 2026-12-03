package com.Hotel.common;
import java.util.List;
public record HistoryPage<T>(List<T> items, long total, int page, int size) {}
