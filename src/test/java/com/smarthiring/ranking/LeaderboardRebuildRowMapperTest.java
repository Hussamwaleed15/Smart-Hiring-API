package com.smarthiring.ranking;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LeaderboardRebuildRowMapperTest {

    private final LeaderboardRebuildService.ApplicationRowMapper mapper =
            new LeaderboardRebuildService.ApplicationRowMapper(new ObjectMapper());

    @Test
    void mapsPostgresArraysWithoutFailingOnDuplicateValuesAndFreesArrays() throws SQLException {
        ResultSet rs = scoredApplicationRow();
        Array skills = sqlArray(new String[]{"Java", "Java", "Redis"});
        Array matched = sqlArray(new String[]{"Java", "Redis"});
        Array missing = sqlArray(new String[]{});
        when(rs.getArray("skills")).thenReturn(skills);
        when(rs.getArray("matched_skills")).thenReturn(matched);
        when(rs.getArray("missing_skills")).thenReturn(missing);

        RankedApplicationRecord record = mapper.mapRow(rs, 0);

        assertEquals(java.util.Set.of("java", "redis"), record.skills());
        assertEquals(java.util.List.of("Java", "Redis"), record.matchedSkills());
        assertEquals(java.util.List.of(), record.missingSkills());
        verify(skills).free();
        verify(matched).free();
        verify(missing).free();
    }

    @Test
    void rejectsScoredDatabaseRowsWithoutScoreInsteadOfBuildingInvalidRecords() throws SQLException {
        ResultSet rs = scoredApplicationRow();
        when(rs.getBigDecimal("score")).thenReturn(null);

        assertThrows(SQLException.class, () -> mapper.mapRow(rs, 0));
    }

    @Test
    void rejectsRowsWithoutAppliedAtInsteadOfInventingCurrentTime() throws SQLException {
        ResultSet rs = scoredApplicationRow();
        when(rs.getTimestamp("applied_at")).thenReturn(null);

        assertThrows(SQLException.class, () -> mapper.mapRow(rs, 0));
    }

    private static ResultSet scoredApplicationRow() throws SQLException {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getString("application_id")).thenReturn("candidate-001");
        when(rs.getLong("job_id")).thenReturn(2001L);
        when(rs.getString("name")).thenReturn("Test Candidate");
        when(rs.getBigDecimal("score")).thenReturn(new BigDecimal("85.50"));
        when(rs.getTimestamp("applied_at")).thenReturn(Timestamp.from(Instant.parse("2026-12-10T10:00:00.123456Z")));
        when(rs.getString("decision")).thenReturn("NEW");
        when(rs.getInt("scored_version")).thenReturn(1);
        when(rs.getBoolean("knocked_out")).thenReturn(false);
        when(rs.getString("breakdown")).thenReturn(null);
        return rs;
    }

    private static Array sqlArray(String[] values) throws SQLException {
        Array array = mock(Array.class);
        when(array.getArray()).thenReturn(values);
        return array;
    }
}
