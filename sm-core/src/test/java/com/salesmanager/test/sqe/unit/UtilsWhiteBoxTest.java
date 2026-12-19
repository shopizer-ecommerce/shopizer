package com.salesmanager.test.sqe.unit;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.salesmanager.core.business.utils.DataUtils;
import com.salesmanager.core.business.utils.NumberUtils;
import com.salesmanager.core.model.merchant.MerchantStore;

class UtilsWhiteBoxTest {

    private MerchantStore store;

    @BeforeEach
    void setUp() { store = new MerchantStore(); }

    @AfterEach
    void tearDown() { store = null; }

    // ---------- NumberUtils.isPositive ----------
    @ParameterizedTest(name = "id={0} -> {1}")
    @CsvSource({ ",false", "0,false", "-1,false", "1,true", "9223372036854775807,true" })
    @DisplayName("isPositive boundary values: null, 0, -1, 1, Long.MAX")
    void isPositive(Long id, boolean expected) {
        assertEquals(expected, NumberUtils.isPositive(id));
    }

    // ---------- DataUtils.trimPostalCode ----------
    @ParameterizedTest(name = "\"{0}\" -> \"{1}\"")
    @CsvSource({ "' 364856-A56 - B888@ ',364856A56B888", "'AB 12',AB12", "'---',''" })
    @DisplayName("trimPostalCode strips every non-alphanumeric character")
    void trimPostalCode(String in, String expected) {
        assertEquals(expected, DataUtils.trimPostalCode(in));
    }

    @Test
    @DisplayName("FAULT EVIDENCE: trimPostalCode(null) -> NullPointerException")
    void trimPostalCode_null() {
        assertThrows(NullPointerException.class, () -> DataUtils.trimPostalCode(null));
    }

    // ---------- DataUtils.getWeight: all four branches ----------
    @ParameterizedTest(name = "base={0} store={1} 10 -> {2}")
    @CsvSource({ "LB,LB,10.0", "LB,KG,22.0", "KG,KG,10.0", "KG,LB,4.55" })
    @DisplayName("getWeight covers same-unit and converted paths (path coverage of the 2x2 branches)")
    void getWeight_paths(String base, String storeUnit, double expected) {
        store.setWeightunitcode(storeUnit);
        assertEquals(expected, DataUtils.getWeight(10.0, store, base), 0.0001);
    }

    @Test
    @DisplayName("FAULT EVIDENCE: kg->lb uses 2.2 so 100 kg gives 220.0 (true value 220.46)")
    void getWeight_roughConstant() {
        store.setWeightunitcode("KG");
        assertEquals(220.0, DataUtils.getWeight(100.0, store, "LB"), 0.0001);
    }

    @Test
    @DisplayName("Unknown base unit silently falls into the KG branch")
    void getWeight_unknownBase() {
        store.setWeightunitcode("KG");
        assertEquals(10.0, DataUtils.getWeight(10.0, store, "XX"), 0.0001);
    }

    // ---------- DataUtils.getMeasure: all four branches ----------
    @ParameterizedTest(name = "base={0} store={1} 10 -> {2}")
    @CsvSource({ "IN,IN,10.0", "IN,CM,25.4", "CM,CM,10.0", "CM,IN,3.9" })
    @DisplayName("getMeasure covers same-unit and converted paths")
    void getMeasure_paths(String base, String storeUnit, double expected) {
        store.setSeizeunitcode(storeUnit);
        assertEquals(expected, DataUtils.getMeasure(10.0, store, base), 0.0001);
    }

    @Test
    @DisplayName("FAULT EVIDENCE: cm->in uses 0.39 so 100 cm gives 39.0 (true value 39.37)")
    void getMeasure_roughConstant() {
        store.setSeizeunitcode("IN");
        assertEquals(39.0, DataUtils.getMeasure(100.0, store, "CM"), 0.0001);
    }

    @Test
    @DisplayName("FAULT EVIDENCE: explicit null store unit code -> NullPointerException (no null guard)")
    void getMeasure_storeUnitNull() {
        store.setSeizeunitcode(null);
        assertThrows(NullPointerException.class, () -> DataUtils.getMeasure(10.0, store, "IN"));
    }
}