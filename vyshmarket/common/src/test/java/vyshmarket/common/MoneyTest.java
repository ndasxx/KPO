package vyshmarket.common;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MoneyTest {

    @Test
    void convertsRublesToCentsWithoutFloatingPointLoss() {
        assertEquals(10050, Money.toCents(100.50));
        assertEquals(100, Money.toCents(1));
        assertEquals(1, Money.toCents(0.01));
    }

    @Test
    void convertsBackToRubles() {
        assertEquals(new BigDecimal("100.50"), Money.toRubles(10050));
        assertEquals(new BigDecimal("0.00"), Money.toRubles(0));
    }

    @Test
    void rejectsInvalidAmounts() {
        assertThrows(IllegalArgumentException.class, () -> Money.toCents(null));
        assertThrows(IllegalArgumentException.class, () -> Money.toCents("сто"));
        assertThrows(IllegalArgumentException.class, () -> Money.toCents(0));
        assertThrows(IllegalArgumentException.class, () -> Money.toCents(-5));
    }

    @Test
    void parsesLargeAmountsExactlyAndRejectsRoundingOrOverflow() {
        assertEquals(Long.MAX_VALUE, Money.toCents(SimpleJson.parse("92233720368547758.07")));
        assertThrows(IllegalArgumentException.class, () -> Money.toCents(SimpleJson.parse("92233720368547758.08")));
        assertThrows(IllegalArgumentException.class, () -> Money.toCents(SimpleJson.parse("1.005")));
    }
}
