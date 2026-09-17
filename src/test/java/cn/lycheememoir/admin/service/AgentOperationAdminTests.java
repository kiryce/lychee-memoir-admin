package cn.lycheememoir.admin.service;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
class AgentOperationAdminTests {
 @Test void exposesOnlyWhitelistedMetadataAndLeavesInterruptedDurationUnknown(){
  var jdbc=mock(JdbcTemplate.class);when(jdbc.queryForObject(anyString(),eq(Boolean.class))).thenReturn(true);
  var row=new HashMap<String,Object>();row.put("operation_id","m");row.put("kind","MODEL");row.put("name","RESPONSES");row.put("status","INTERRUPTED");row.put("started_at",Timestamp.from(Instant.now()));row.put("first_activity_at",null);row.put("finished_at",null);
  row.put("metadata","{\"input_tokens\":200,\"cached_tokens\":100,\"prompt\":\"PRIVATE_PROMPT\",\"credentials\":\"PRIVATE_KEY\"}");
  when(jdbc.queryForList(anyString(),eq("r"))).thenReturn(List.of(row));
  var result=new AgentRunAdminService(jdbc,new ObjectMapper()).operations("r").get(0);
  assertThat(result.get("cache_rate")).isEqualTo("50.0%");assertThat(result.get("elapsed")).isEqualTo("未采集");assertThat(result.get("first_delta")).isEqualTo("未采集");assertThat(result.toString()).doesNotContain("PRIVATE_PROMPT","PRIVATE_KEY","credentials");
 }
 @Test void oldSchemaHasNoInventedCallDetails(){var jdbc=mock(JdbcTemplate.class);when(jdbc.queryForObject(anyString(),eq(Boolean.class))).thenReturn(false);assertThat(new AgentRunAdminService(jdbc,new ObjectMapper()).operations("old")).isEmpty();}
}
