package com.salesmanager.test.sqe.unit;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.salesmanager.core.business.utils.CreditCardUtils;

@SuppressWarnings("deprecation")
class CreditCardUtilsWhiteBoxTest {

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({ "4111111111111111,4111XXXXXXXXXX1111", "1234567890,1234XXXXXXXXXX7890" })
    @DisplayName("maskCardNumber keeps first 4 and last 4 chars (incl. boundary length 10)")
    void mask_valid(String in, String expected) throws Exception {
        assertEquals(expected, CreditCardUtils.maskCardNumber(in));
    }

    @ParameterizedTest(name = "\"{0}\" is too short")
    @CsvSource({ "123456789", "''" })
    @DisplayName("maskCardNumber throws for fewer than 10 characters (length 9 boundary and empty)")
    void mask_tooShort(String in) {
        Exception e = assertThrows(Exception.class, () -> CreditCardUtils.maskCardNumber(in));
        assertEquals("Invalid number of digits", e.getMessage());
    }

    @Test
    @DisplayName("FAULT EVIDENCE: null input -> NullPointerException instead of a validation error")
    void mask_null() {
        assertThrows(NullPointerException.class, () -> CreditCardUtils.maskCardNumber(null));
    }

    @Test
    @DisplayName("FAULT EVIDENCE: masked output is always 18 chars, even for a 19-digit card")
    void mask_fixedLength() throws Exception {
        assertEquals(18, CreditCardUtils.maskCardNumber("4111111111111111111").length());
    }
}