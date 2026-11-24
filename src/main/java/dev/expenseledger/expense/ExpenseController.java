package dev.expenseledger.expense;

import static dev.expenseledger.web.OpenApiConfiguration.BEARER_AUTH;

import java.net.URI;
import java.security.Principal;
import java.util.UUID;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(ExpenseController.PATH)
@Tag(name = "Expenses")
@SecurityRequirement(name = BEARER_AUTH)
class ExpenseController {
    static final String PATH = "/api/v1/expenses";

    private final ExpenseService expenses;

    ExpenseController(ExpenseService expenses) {
        this.expenses = expenses;
    }

    @PostMapping
    @Operation(summary = "Create an expense")
    @ApiResponse(responseCode = "201", description = "Expense created", useReturnTypeSchema = true)
    ResponseEntity<Expense> create(Principal principal, @Valid @RequestBody ExpenseRequest request) {
        Expense created = expenses.create(owner(principal), request.details());
        return ResponseEntity.created(URI.create(PATH + "/" + created.id())).body(created);
    }

    @GetMapping
    @Operation(summary = "List your expenses")
    ExpenseService.ExpensePage list(Principal principal,
                                    @RequestParam(defaultValue = "0") @Min(0) int page,
                                    @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return expenses.list(owner(principal), page, size);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get an expense by ID")
    Expense get(Principal principal, @PathVariable UUID id) {
        return expenses.get(owner(principal), id);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Replace an expense")
    Expense replace(Principal principal, @PathVariable UUID id, @Valid @RequestBody ExpenseRequest request) {
        return expenses.replace(owner(principal), id, request.details());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete an expense")
    void delete(Principal principal, @PathVariable UUID id) {
        expenses.delete(owner(principal), id);
    }

    private static UUID owner(Principal principal) {
        return UUID.fromString(principal.getName());
    }
}
