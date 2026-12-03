package com.cityregions.realestate.client;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class NaturalStringComparatorTest {
    @Test
    void sortsCyrillicNamesAndEmbeddedNumbersNaturally() {
        List<String> sorted = List.of("улица 10", "улица 2", "Арбат 1").stream()
                .sorted(NaturalStringComparator.INSTANCE)
                .toList();

        assertEquals(List.of("Арбат 1", "улица 2", "улица 10"), sorted);
    }
}
