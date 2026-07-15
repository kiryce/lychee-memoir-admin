package cn.lycheememoir.admin.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cn.lycheememoir.admin.service.AdminDataService.UserDetail;
import jakarta.servlet.http.HttpServletRequest;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.RowMapper;

class AdminDataServiceMonthlyLycheeTests {

    @SuppressWarnings({"rawtypes", "unchecked"})
    @Test
    void userListIncludesActiveMonthlyLycheeInDisplayedTotal() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(0L);
        when(jdbcTemplate.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());
        AdminDataService service = new AdminDataService(jdbcTemplate, null, null, null);

        service.users(null, null, false, 0, 20);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).query(sql.capture(), any(RowMapper.class), any(Object[].class));
        assertThat(sql.getValue())
                .contains("monthly_lychee_expires_at > CURRENT_TIMESTAMP")
                .contains("coalesce(u.monthly_lychee_count, 0) else 0 end as monthly_lychee_count")
                .contains("+ case when u.monthly_lychee_expires_at > CURRENT_TIMESTAMP");
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    @Test
    void userDetailIncludesActiveMonthlyLycheeInDisplayedTotal() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.queryForObject(anyString(), any(RowMapper.class), eq(33L))).thenReturn(mock(UserDetail.class));
        AdminDataService service = new AdminDataService(jdbcTemplate, null, null, null);

        service.userDetail(33L);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).queryForObject(sql.capture(), any(RowMapper.class), eq(33L));
        assertThat(sql.getValue())
                .contains("monthly_lychee_expires_at > CURRENT_TIMESTAMP")
                .contains("coalesce(u.monthly_lychee_count, 0) else 0 end as monthly_lychee_count")
                .contains("+ case when u.monthly_lychee_expires_at > CURRENT_TIMESTAMP");
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    @Test
    void permanentAdjustmentPreservesMonthlyLycheeAndUsesFullBalance() throws Exception {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        AdminAuditService auditService = mock(AdminAuditService.class);
        ResultSet resultSet = mock(ResultSet.class);
        when(resultSet.next()).thenReturn(true);
        when(resultSet.getLong("id")).thenReturn(33L);
        when(resultSet.getString("phone")).thenReturn("18026488922");
        when(resultSet.getInt("permanent_lychee_count")).thenReturn(474);
        when(resultSet.getInt("monthly_lychee_count")).thenReturn(15_000);
        when(resultSet.getInt("daily_lychee_count")).thenReturn(10);
        when(resultSet.getObject("daily_lychee_date", LocalDate.class)).thenReturn(LocalDate.now());
        when(resultSet.getInt("lychee_count")).thenReturn(15_484);
        when(jdbcTemplate.query(anyString(), any(ResultSetExtractor.class), eq(33L))).thenAnswer(invocation -> {
            ResultSetExtractor extractor = invocation.getArgument(1);
            return extractor.extractData(resultSet);
        });
        AdminDataService service = new AdminDataService(jdbcTemplate, auditService, null, null);

        service.adjustUserLychee(
                33L,
                null,
                100,
                0,
                "测试调整",
                "admin",
                mock(HttpServletRequest.class)
        );

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> arguments = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate, times(2)).update(sql.capture(), arguments.capture());
        List<String> statements = sql.getAllValues();
        List<Object[]> values = arguments.getAllValues();
        int userUpdate = indexContaining(statements, "update public.app_user");
        int ledgerInsert = indexContaining(statements, "insert into public.lychee_ledger");

        assertThat(values.get(userUpdate)).containsExactly(574, 10, LocalDate.now(), 15_584, 33L);
        assertThat(values.get(ledgerInsert)[2]).isEqualTo(15_584);
        assertThat(values.get(ledgerInsert)[3].toString()).contains("会员月度荔枝 15000（保持不变）");
    }

    private int indexContaining(List<String> statements, String fragment) {
        for (int index = 0; index < statements.size(); index++) {
            if (statements.get(index).contains(fragment)) {
                return index;
            }
        }
        throw new AssertionError("SQL not found: " + fragment);
    }
}
