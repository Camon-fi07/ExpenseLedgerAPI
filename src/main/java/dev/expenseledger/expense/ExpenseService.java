package dev.expenseledger.expense;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
class ExpenseService {
    private final ExpenseRepository repository;

    ExpenseService(ExpenseRepository repository) {
        this.repository = repository;
    }

    Expense create(UUID ownerId, Expense.Details details) {
        validateDate(details);
        return repository.insert(ownerId, UUID.randomUUID(), details);
    }

    Expense get(UUID ownerId, UUID id) {
        return repository.find(ownerId, id).orElseThrow(ExpenseService::notFound);
    }

    ExpensePage list(UUID ownerId, int page, int size) {
        List<Expense> results = repository.findPage(ownerId, size + 1, (long) page * size);
        boolean hasMore = results.size() > size;
        return new ExpensePage(results.stream().limit(size).toList(), page, size, hasMore);
    }

    Expense replace(UUID ownerId, UUID id, Expense.Details details) {
        validateDate(details);
        return repository.replace(ownerId, id, details).orElseThrow(ExpenseService::notFound);
    }

    void delete(UUID ownerId, UUID id) {
        if (!repository.delete(ownerId, id)) {
            throw notFound();
        }
    }

    private static void validateDate(Expense.Details details) {
        int year = details.spentOn().getYear();
        if (year < 1 || year > 9999) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "spentOn must have a year from 0001 to 9999");
        }
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Expense not found");
    }

    record ExpensePage(List<Expense> items, int page, int size, boolean hasMore) {}
}
