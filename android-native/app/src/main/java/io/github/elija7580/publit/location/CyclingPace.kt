// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.location

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import io.github.elija7580.publit.data.SmartRouting
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * Your usual cycling speed (wish #30 "Import bike speed", CyclingPace on iOS), so bike routes and Bike & Ride plan
 * at your pace: from the bike rides in Health Connect (exercise sessions of the last 180 days, distance over time;
 * indoor bikes left out). Read on the device only; only the speed is kept.
 */
object CyclingPace {
    val permissions = setOf(
        HealthPermission.getReadPermission(ExerciseSessionRecord::class),
        HealthPermission.getReadPermission(DistanceRecord::class),
    )

    fun available(ctx: Context) = WalkingPace.available(ctx)

    suspend fun granted(ctx: Context): Boolean = runCatching {
        HealthConnectClient.getOrCreate(ctx).permissionController.getGrantedPermissions().containsAll(permissions)
    }.getOrDefault(false)

    /** Measures and stores the speed in m/s; null without enough cycling or without access. */
    suspend fun measure(ctx: Context): Double? {
        if (!available(ctx) || !granted(ctx)) return null
        val client = HealthConnectClient.getOrCreate(ctx)
        val end = Instant.now()
        val v = runCatching {
            val sessions = client.readRecords(ReadRecordsRequest(ExerciseSessionRecord::class,
                TimeRangeFilter.between(end.minus(180, ChronoUnit.DAYS), end), ascendingOrder = false, pageSize = 200)).records
                .filter { it.exerciseType == ExerciseSessionRecord.EXERCISE_TYPE_BIKING }
                .take(60)
            val rides = sessions.mapNotNull { s ->
                val meters = client.aggregate(AggregateRequest(setOf(DistanceRecord.DISTANCE_TOTAL), TimeRangeFilter.between(s.startTime, s.endTime)))[DistanceRecord.DISTANCE_TOTAL]?.inMeters
                    ?: return@mapNotNull null
                meters to Duration.between(s.startTime, s.endTime).seconds.toDouble()
            }
            SmartRouting.cyclingSpeed(rides)
        }.getOrNull()?.takeIf { it in SmartRouting.cyclingSpeedRange } ?: return null
        SmartRouting.prefs?.edit()?.putFloat(SmartRouting.MEASURED_CYCLING_SPEED, v.toFloat())?.apply()
        return v
    }
}
