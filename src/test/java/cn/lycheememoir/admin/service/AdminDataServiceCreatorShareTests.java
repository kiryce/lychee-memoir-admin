package cn.lycheememoir.admin.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class AdminDataServiceCreatorShareTests {

    @Test
    void previewsConservativeRevenueWithCurrentSubsidy() {
        AdminDataService.CreatorProgramConfig config = new AdminDataService.CreatorProgramConfig(
                1L, 20_000, 5_000, 100, 42, 534, 100, "admin", null);

        assertThat(config.trialRevenueYuan()).isEqualTo("0.4200");
        assertThat(config.trialCostYuan()).isEqualTo("0.1873");
        assertThat(config.trialProfitYuan()).isEqualTo("0.2327");
        assertThat(config.trialCreatorYuan()).isEqualTo("0.4654");
        assertThat(config.trialAccessCreatorYuan()).isEqualTo("0.2100");
    }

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
                100,
                42,
                534,
                100,
                "admin",
                null
        )).doesNotThrowAnyException();
    }
}
