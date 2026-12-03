package com.cityregions.realestate.client;

import java.text.Collator;
import java.util.Comparator;
import java.util.Locale;

final class NaturalStringComparator implements Comparator<String> {
    static final NaturalStringComparator INSTANCE = new NaturalStringComparator();

    private final Collator collator = Collator.getInstance(Locale.forLanguageTag("ru"));

    private NaturalStringComparator() {
        collator.setStrength(Collator.PRIMARY);
    }

    @Override
    public int compare(String left, String right) {
        int leftIndex = 0;
        int rightIndex = 0;
        while (leftIndex < left.length() && rightIndex < right.length()) {
            if (Character.isDigit(left.charAt(leftIndex)) && Character.isDigit(right.charAt(rightIndex))) {
                int leftEnd = digitEnd(left, leftIndex);
                int rightEnd = digitEnd(right, rightIndex);
                int leftSignificant = skipZeroes(left, leftIndex, leftEnd);
                int rightSignificant = skipZeroes(right, rightIndex, rightEnd);
                int significantLength = Integer.compare(
                        leftEnd - leftSignificant,
                        rightEnd - rightSignificant
                );
                if (significantLength != 0) {
                    return significantLength;
                }
                int number = compareDigits(left, leftSignificant, right, rightSignificant, leftEnd - leftSignificant);
                if (number != 0) {
                    return number;
                }
                int zeroPadding = Integer.compare(leftEnd - leftIndex, rightEnd - rightIndex);
                if (zeroPadding != 0) {
                    return zeroPadding;
                }
                leftIndex = leftEnd;
                rightIndex = rightEnd;
                continue;
            }

            int leftEnd = textEnd(left, leftIndex);
            int rightEnd = textEnd(right, rightIndex);
            int text = collator.compare(left.substring(leftIndex, leftEnd), right.substring(rightIndex, rightEnd));
            if (text != 0) {
                return text;
            }
            leftIndex = leftEnd;
            rightIndex = rightEnd;
        }

        int remaining = Integer.compare(left.length() - leftIndex, right.length() - rightIndex);
        if (remaining != 0) {
            return remaining;
        }
        int caseInsensitive = left.compareToIgnoreCase(right);
        return caseInsensitive != 0 ? caseInsensitive : left.compareTo(right);
    }

    private static int digitEnd(String value, int start) {
        int end = start;
        while (end < value.length() && Character.isDigit(value.charAt(end))) {
            end++;
        }
        return end;
    }

    private static int skipZeroes(String value, int start, int end) {
        while (start < end && value.charAt(start) == '0') {
            start++;
        }
        return start;
    }

    private static int compareDigits(String left, int leftStart, String right, int rightStart, int length) {
        for (int i = 0; i < length; i++) {
            int digit = Character.compare(left.charAt(leftStart + i), right.charAt(rightStart + i));
            if (digit != 0) {
                return digit;
            }
        }
        return 0;
    }

    private static int textEnd(String value, int start) {
        int end = start;
        while (end < value.length() && !Character.isDigit(value.charAt(end))) {
            end++;
        }
        return end;
    }
}
