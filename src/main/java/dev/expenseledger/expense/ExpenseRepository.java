package dev.expenseledger.expense;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class ExpenseRepository {
    private static final String COLUMNS = "id, amount, currency, category, spent_on, description";
    private static final RowMapper<Expense> ROW_MAPPER = (row, index) -> new Expense(
            row.getObject("id", UUID.class),
            row.getBigDecimal("amount"),
            Expense.Currency.valueOf(row.getString("currency")),
            Expense.Category.valueOf(row.getString("category")),
            row.getObject("spent_on", LocalDate.class),
            row.getString("description"));

    private final JdbcClient database;

    ExpenseRepository(JdbcClient database) {
        this.database = database;
    }

    Expense insert(UUID ownerId, UUID id, Expense.Details details) {
        return bindDetails(database.sql("""
                INSERT INTO expenses (id, owner_id, amount, currency, category, spent_on, description)
                VALUES (:id, :ownerId, :amount, :currency, :category, :spentOn, :description)
                RETURNING %s
                """.formatted(COLUMNS)), details)
                .param("id", id)
                .param("ownerId", ownerId)
                .query(ROW_MAPPER)
                .single();
    }

    Optional<Expense> find(UUID ownerId, UUID id) {
        return database.sql("SELECT " + COLUMNS + " FROM expenses WHERE owner_id = :ownerId AND id = :id")
                .param("ownerId", ownerId)
                .param("id", id)
                .query(ROW_MAPPER)
                .optional();
    }

    List<Expense> findPage(UUID ownerId, int limit, long offset) {
        return database.sql("""
                SELECT %s FROM expenses WHERE owner_id = :ownerId
                ORDER BY spent_on DESC, id DESC
                LIMIT :limit OFFSET :offset
                """.formatted(COLUMNS))
                .param("ownerId", ownerId)
                .param("limit", limit)
                .param("offset", offset)
                .query(ROW_MAPPER)
                .list();
    }

    Optional<Expense> replace(UUID ownerId, UUID id, Expense.Details details) {
        return bindDetails(database.sql("""
                UPDATE expenses
                SET amount = :amount, currency = :currency, category = :category,
                    spent_on = :spentOn, description = :description
                WHERE owner_id = :ownerId AND id = :id
                RETURNING %s
                """.formatted(COLUMNS)), details)
                .param("ownerId", ownerId)
                .param("id", id)
                .query(ROW_MAPPER)
                .optional();
    }

    boolean delete(UUID ownerId, UUID id) {
        return database.sql("DELETE FROM expenses WHERE owner_id = :ownerId AND id = :id")
                .param("ownerId", ownerId)
                .param("id", id)
                .update() == 1;
    }

    private static JdbcClient.StatementSpec bindDetails(JdbcClient.StatementSpec statement, Expense.Details details) {
        return statement
                .param("amount", details.amount())
                .param("currency", details.currency().name())
                .param("category", details.category().name())
                .param("spentOn", details.spentOn())
                .param("description", details.description());
    }
}
