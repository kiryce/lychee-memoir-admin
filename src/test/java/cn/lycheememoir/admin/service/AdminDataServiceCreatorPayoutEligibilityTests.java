package cn.lycheememoir.admin.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class AdminDataServiceCreatorPayoutEligibilityTests {

    @SuppressWarnings({"rawtypes", "unchecked"})
    @Test
    void payableCreatorQueryExcludesIneligibleLedgers() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.query(anyString(), any(RowMapper.class))).thenReturn(List.of());
        AdminDataService service = new AdminDataService(jdbcTemplate, null, null, null);

        service.creatorPayableRows();

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).query(sql.capture(), any(RowMapper.class));
        assertThat(sql.getValue()).contains("coalesce(e.payout_eligible, true) = true");
        assertThat(sql.getValue()).contains("e.earning_type = 'PROMOTIONAL_SUBSIDY'");
        assertThat(sql.getValue()).contains("as consumed_lychee");
        assertThat(sql.getValue()).contains("as subsidy_lychee");
    }
}
