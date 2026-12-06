package com.proyecto.fitpro.tenant;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

final class OperationsDtos {
    private OperationsDtos() {}

    enum Method { CASH, TRANSFER, CARD, OTHER }
    enum PaymentStatus { RECEIVED, VOIDED }
    enum AttendanceStatus { OPEN, CLOSED, VOIDED }
    record NewPayment(@NotNull UUID requestKey, @NotNull @Positive Integer subscriptionId,
                      @NotNull @DecimalMin("0.01") @Digits(integer = 13, fraction = 2) BigDecimal amount,
                      @NotNull Method method, @NotNull LocalDate receivedOn) {}
    record CheckIn(@NotNull UUID requestKey, @NotNull @Positive Integer clientId) {}
    record IssueToken(@NotNull @Positive Integer clientId) {}
    record RedeemToken(@NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{43}") String token) {}
    record Reason(@NotBlank @Size(max = 200) String reason) {}
    record Payment(long id, int clientId, String member, int subscriptionId, BigDecimal amount,
                   Method method, LocalDate receivedOn, PaymentStatus status, LocalDateTime createdUtc,
                   LocalDateTime voidedUtc, String voidReason) {}
    record Ledger(LocalDate from, LocalDate toExclusive, BigDecimal contracted, BigDecimal received,
                  BigDecimal collectedOnContracts, BigDecimal outstanding) {}
    record Balance(BigDecimal contracted, BigDecimal received, BigDecimal outstanding) {}
    record Attendance(long id, int clientId, String member, LocalDate day, LocalDateTime entryUtc,
                      LocalDateTime exitUtc, AttendanceStatus status, String voidReason) {}
    record AttendanceSummary(LocalDate today, long daily, long weekly, long monthly) {}
    record Token(String token, int seconds) {}
}
