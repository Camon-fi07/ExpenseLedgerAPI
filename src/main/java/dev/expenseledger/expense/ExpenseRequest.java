package dev.expenseledger.expense;

import java.math.BigDecimal;
import java.time.LocalDate;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

record ExpenseRequest(
        @NotNull @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal amount,
        @NotNull Expense.Currency currency,
        @NotNull Expense.Category category,
        @NotNull LocalDate spentOn,
        @NotBlank @Size(max = 200) @Pattern(regexp = "[^\\x00]*") String description) {
    Expense.Details details() {
        return new Expense.Details(amount, currency, category, spentOn, description.strip());
    }
}
