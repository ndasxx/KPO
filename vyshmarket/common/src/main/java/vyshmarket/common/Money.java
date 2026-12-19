package vyshmarket.common;

import java.math.BigDecimal;

public final class Money {

    private static final BigDecimal MAX_AMOUNT = BigDecimal.valueOf(Long.MAX_VALUE, 2);

    private Money() {
    }

    public static long toCents(Object amount) {
        if (!(amount instanceof Number number)) {
            throw new IllegalArgumentException("Поле 'amount' должно быть числом в рублях");
        }
        try {
            BigDecimal rubles = new BigDecimal(number.toString()).stripTrailingZeros();
            if (rubles.signum() <= 0 || rubles.scale() > 2) {
                throw new IllegalArgumentException("Сумма должна быть положительной и кратной копейке");
            }
            if (rubles.compareTo(MAX_AMOUNT) > 0) {
                throw new IllegalArgumentException("Сумма вне допустимого диапазона");
            }
            return rubles.movePointRight(2).longValueExact();
        } catch (ArithmeticException | NumberFormatException e) {
            throw new IllegalArgumentException("Сумма вне допустимого диапазона");
        }
    }

    public static BigDecimal toRubles(long cents) {
        return BigDecimal.valueOf(cents, 2);
    }
}
