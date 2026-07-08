package cn.lycheememoir.admin.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.lang.reflect.Method;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class AdminDataServiceBusinessMetricsTests {

    @Test
    void businessValueSummaryFormatsCoreRevenueMetrics() {
        AdminDataService.BehaviorSummary summary = new AdminDataService.BehaviorSummary(
                100,
                12,
                10,
                5,
                20,
                540,
                3,
                2,
                2000,
                1,
                4,
                6
        );
        AdminDataService.BusinessValueSummary value = new AdminDataService.BusinessValueSummary(
                1,
                1,
                270,
                270,
                1,
                270,
                270
        );

        assertThat(value.arpuYuan(summary)).isEqualTo("2.00");
        assertThat(value.arppuYuan(summary)).isEqualTo("10.00");
        assertThat(value.activeUserPaymentRateText(summary)).isEqualTo("20.00%");
        assertThat(value.repeatPurchaseRateText(summary)).isEqualTo("50.00%");
        assertThat(value.lycheePerAiUserText(summary)).isEqualTo("108.00");
        assertThat(value.avgToolRevenueYuan()).isEqualTo("2.70");
        assertThat(value.avgCreatorWorkRevenueYuan()).isEqualTo("2.70");
    }

    @Test
    void toolAndCreatorRowsExposeEstimatedRevenue() {
        AdminDataService.TopBehaviorObjectRow tool = new AdminDataService.TopBehaviorObjectRow(
                "tool-1",
                "测试工具",
                10,
                5,
                3,
                2,
                2,
                270
        );
        AdminDataService.CreatorWorkRevenueRow creatorWork = new AdminDataService.CreatorWorkRevenueRow(
                "tool-1",
                "测试工具",
                9,
                "13800000000",
                "创作者",
                2,
                270,
                270,
                100,
                170,
                34
        );

        assertThat(tool.estimatedRevenueYuan()).isEqualTo("2.70");
        assertThat(tool.avgRunRevenueYuan()).isEqualTo("1.35");
        assertThat(creatorWork.grossRevenueYuan()).isEqualTo("2.70");
        assertThat(creatorWork.platformCostYuan()).isEqualTo("1.00");
        assertThat(creatorWork.profitYuan()).isEqualTo("1.70");
        assertThat(creatorWork.creatorAmountYuan()).isEqualTo("0.34");
        assertThat(creatorWork.avgUsageRevenueYuan()).isEqualTo("1.35");
    }

    @Test
    void chartDataJsonIncludesChineseLabelsAndMoneyFields() throws Exception {
        ObjectMapper objectMapper = new ObjectMapper();
        AdminDataService service = new AdminDataService(null, null, objectMapper, null);
        Method method = AdminDataService.class.getDeclaredMethod(
                "analyticsChartDataJson",
                List.class,
                List.class,
                List.class,
                List.class,
                List.class,
                List.class
        );
        method.setAccessible(true);

        String json = (String) method.invoke(
                service,
                List.of(new AdminDataService.BehaviorTrendRow(LocalDate.of(2026, 7, 8), 10, 4, 8, 270, 2, 2000, 3, 2)),
                List.of(new AdminDataService.ConversionMetric("创建订单 -> 支付成功", 10, 6)),
                List.of(new AdminDataService.EventBreakdownRow("PAYMENT_SUCCESS", "REVENUE", 6, 4, 0, 2000)),
                List.of(new AdminDataService.SourceBreakdownRow("首页推荐", 12, 8, 5, 2, 2000)),
                List.of(new AdminDataService.TopBehaviorObjectRow("tool-1", "中文工具", 20, 10, 4, 3, 3, 270)),
                List.of(new AdminDataService.CreatorWorkRevenueRow("tool-1", "创作者作品", 9, "13800000000", "创作者", 2, 270, 270, 100, 170, 34))
        );

        JsonNode root = objectMapper.readTree(json);
        assertThat(root.get("trend").get(0).get("revenueCents").asLong()).isEqualTo(2000);
        assertThat(root.get("funnel").get(0).get("rate").asDouble()).isEqualTo(60.0);
        assertThat(root.get("events").get(0).get("label").asText()).isEqualTo("PAYMENT_SUCCESS");
        assertThat(root.get("sources").get(0).get("label").asText()).isEqualTo("首页推荐");
        assertThat(root.get("tools").get(0).get("label").asText()).isEqualTo("中文工具");
        assertThat(root.get("tools").get(0).get("shares").asLong()).isEqualTo(4);
        assertThat(root.get("tools").get(0).get("shareOpens").asLong()).isEqualTo(3);
        assertThat(root.get("tools").get(0).get("estimatedRevenueCents").asLong()).isEqualTo(270);
        assertThat(root.get("creatorWorks").get(0).get("label").asText()).isEqualTo("创作者作品");
        assertThat(root.get("creatorWorks").get(0).get("creatorAmountCents").asLong()).isEqualTo(34);
    }

    @Test
    void chartDataJsonKeepsEmptyCollectionsRenderable() throws Exception {
        ObjectMapper objectMapper = new ObjectMapper();
        AdminDataService service = new AdminDataService(null, null, objectMapper, null);
        Method method = AdminDataService.class.getDeclaredMethod(
                "analyticsChartDataJson",
                List.class,
                List.class,
                List.class,
                List.class,
                List.class,
                List.class
        );
        method.setAccessible(true);

        String json = (String) method.invoke(service, List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
        JsonNode root = objectMapper.readTree(json);

        assertThat(root.get("trend")).isEmpty();
        assertThat(root.get("funnel")).isEmpty();
        assertThat(root.get("events")).isEmpty();
        assertThat(root.get("sources")).isEmpty();
        assertThat(root.get("tools")).isEmpty();
        assertThat(root.get("creatorWorks")).isEmpty();
    }
}
