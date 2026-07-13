package cn.lycheememoir.admin.service;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class AdminDataServiceCreatorShareTests {

    @Test
    void acceptsSubsidizedSharesAboveOneHundredPercent() {
        AdminDataService service = new AdminDataService(
                mock(JdbcTemplate.class),
                mock(AdminAuditService.class),
                null,
                null
        );

        assertThatCode(() -> service.updateCreatorProgramConfig(
                15_000,
                20_000,
                270,
                100,
                "admin",
                null
        )).doesNotThrowAnyException();
    }
}
