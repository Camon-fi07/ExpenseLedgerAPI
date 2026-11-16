package dev.expenseledger.expense;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

record Expense(UUID id, BigDecimal amount, Currency currency, Category category,
               LocalDate spentOn, String description) {
    record Details(BigDecimal amount, Currency currency, Category category,
                   LocalDate spentOn, String description) {}

    enum Currency {
        EUR, GBP, USD
    }

    enum Category {
        FOOD, TRANSPORT, HOUSING, OTHER
    }
}
