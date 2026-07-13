package cn.lycheememoir.admin.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

class SchemaMaintenanceCreatorPayoutEligibilityTests {

    @Test
    void schemaAddsPayoutEligibilityWithHistoricalRowsEligibleByDefault() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);

        new SchemaMaintenance(jdbcTemplate).run(null);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate, atLeastOnce()).execute(sql.capture());
        assertThat(sql.getAllValues()).anySatisfy(statement -> assertThat(statement)
                .contains("ADD COLUMN IF NOT EXISTS payout_eligible boolean NOT NULL DEFAULT true"));
    }
}
