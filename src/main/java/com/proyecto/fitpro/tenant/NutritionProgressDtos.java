package com.proyecto.fitpro.tenant;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

final class NutritionProgressDtos {

    private NutritionProgressDtos() {}

    enum Purpose { COACHING, OPERATIONAL_SUPPORT }

    record NewRecommendation(@NotNull @Positive Integer clienteId,
                             @NotNull @Valid RecommendationDetails recomendacion) {}

    record RecommendationDetails(
        @NotBlank @Size(max = 50) String tipoComida, @NotNull @Min(0) @Max(10000) Integer calorias,
        @NotNull @DecimalMin("0") @DecimalMax("1000") @Digits(integer = 4, fraction = 2) BigDecimal proteinasGramos,
        @NotNull @DecimalMin("0") @DecimalMax("1000") @Digits(integer = 4, fraction = 2) BigDecimal carbohidratosGramos,
        @NotNull @DecimalMin("0") @DecimalMax("1000") @Digits(integer = 4, fraction = 2) BigDecimal grasasGramos,
        @Size(max = 4000) String descripcion
    ) {}

    record Recommendation(int id, int clienteId, String tipoComida, int calorias, BigDecimal proteinasGramos,
                          BigDecimal carbohidratosGramos, BigDecimal grasasGramos, String descripcion) {}

    record MeasurementDetails(
        @NotNull @Positive @DecimalMax("700") @Digits(integer = 3, fraction = 2) BigDecimal pesoKg,
        @NotNull @DecimalMin("0.40") @DecimalMax("2.80") @Digits(integer = 1, fraction = 3) BigDecimal estaturaMetros
    ) {}

    record Measurement(LocalDate fecha, BigDecimal pesoKg, BigDecimal estaturaMetros,
                       BigDecimal imc, BigDecimal cambioPesoKg) {}

    record AccessRequest(@NotBlank @Email @Size(max = 254) String email, @NotNull Purpose proposito,
                         @NotNull @Min(1) @Max(30) Integer dias) {}

    record GrantedAccess(long id, String email, Purpose proposito, LocalDateTime venceUtc) {}
}
