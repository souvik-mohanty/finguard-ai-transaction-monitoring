package com.finguard.transaction;

import com.finguard.account.Account;
import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/statements")
class StatementController {
    enum Direction { DEBIT, CREDIT }

    record Row(@NotNull @PastOrPresent LocalDate date,
               @JsonFormat(shape = JsonFormat.Shape.STRING)
               @NotNull @DecimalMin("0.01") @Digits(integer = 17, fraction = 2) BigDecimal amount,
               @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency,
               @NotNull Direction direction, @Size(max = 240) String description,
               @Size(max = 120) String reference) {}

    record Preview(String bankAccountNumber, List<Row> rows) {}
    record Confirm(@NotBlank @Pattern(regexp = Account.BANK_NUMBER) String bankAccountNumber,
                   @NotEmpty @Size(max = 150) List<@NotNull @Valid Row> rows) {}
    record Result(UUID accountId, int imported, int duplicates, List<UUID> transactionIds) {}

    private final StatementReader reader;
    private final StatementImport importer;

    StatementController(StatementReader reader, StatementImport importer) {
        this.reader = reader;
        this.importer = importer;
    }

    // Extraction gives the owner a reviewable draft and writes nothing to the database.
    @PostMapping(value = "/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    Preview preview(@RequestParam("file") MultipartFile file) {
        return reader.preview(file);
    }

    @PostMapping("/import")
    Result confirm(@Valid @RequestBody Confirm request, @AuthenticationPrincipal Jwt jwt) {
        return importer.save(UUID.fromString(jwt.getSubject()), request);
    }
}

// Technical overview
// Both endpoints require a customer or platform-admin JWT.
// Preview reads one PDF and returns structured transaction candidates.
// Confirmation validates the reviewed account number and transaction rows.
// Bank account numbers are strings so leading zeros survive round trips.
// Amounts use BigDecimal, and direction determines whether funds left or entered.
// The JWT subject identifies the workspace for writes.
// Beginner explanation
// Uploading produces a draft. After checking it, click Import to save its rows.
