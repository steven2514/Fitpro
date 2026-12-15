package com.proyecto.fitpro.tenant;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.proyecto.fitpro.tenant.ActiveWorkoutData.*;
import static org.assertj.core.api.Assertions.assertThat;

class ActiveWorkoutDataTest {
    @Test
    void totalsExcludeUnfinishedAndTimedVolumeAndSeparateWarmups() {
        var warmup = new ActualSet(UUID.randomUUID(), SetType.WARMUP, true, 5, null, new BigDecimal("12.50"), null, null);
        var work = new ActualSet(UUID.randomUUID(), SetType.WORKING, true, 8, null, new BigDecimal("30.25"), null, null);
        var undone = new ActualSet(UUID.randomUUID(), SetType.WORKING, false, 12, null, BigDecimal.TEN, null, null);
        var timed = new ActualSet(UUID.randomUUID(), SetType.WORKING, true, null, 40, BigDecimal.TEN, null, null);
        var summary = Summary.from(new Journal(List.of(
            new Entry(UUID.randomUUID(), null, "Remo", Measurement.REPS, "", List.of(warmup, work, undone)),
            new Entry(UUID.randomUUID(), null, "Plancha", Measurement.DURATION, "", List.of(timed)),
            new Entry(UUID.randomUUID(), null, "Press", Measurement.REPS, "", List.of(undone))), "", ""));
        assertThat(summary.exercises()).isEqualTo(2);
        assertThat(summary.warmupVolume()).isEqualByComparingTo("62.50");
        assertThat(summary.workingVolume()).isEqualByComparingTo("242.00");
        assertThat(summary.workingSets()).isEqualTo(2);
        assertThat(summary.workingReps()).isEqualTo(8);
    }

    @Test
    void aPausedSessionDoesNotAccumulateEffectiveTime() {
        Instant now = Instant.parse("2026-12-01T13:00:00Z");
        var workout = new Stored(7, Status.PAUSED, 2, now.minusSeconds(300), null, null, 120000,
            new Snapshot(Source.FREE, null, null, null, "Libre", List.of()), new Journal(List.of(), "", ""));
        assertThat(workout.view(now.plusSeconds(30)).effectiveMillis()).isEqualTo(120000);
        assertThat(workout.view(now.plusSeconds(30)).totalMillis()).isEqualTo(330000);
    }
}
