package cn.lycheememoir.admin.controller;

import cn.lycheememoir.admin.service.AdminDataService;
import cn.lycheememoir.admin.service.PageResult;
import jakarta.servlet.http.HttpServletRequest;
import java.security.Principal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/tool-data")
public class AdminToolDataApiController {

    private final AdminDataService dataService;

    public AdminToolDataApiController(AdminDataService dataService) {
        this.dataService = dataService;
    }

    @GetMapping("/spaces")
    public PageResult<AdminDataService.ToolDataSpaceRow> spaces(
            @RequestParam(required = false) String scope,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return dataService.toolDataSpaces(scope, status, keyword, page, size);
    }

    @GetMapping("/spaces/{baseId}")
    public AdminDataService.ToolDataSpaceDetail space(@PathVariable long baseId) {
        return dataService.toolDataSpace(baseId);
    }

    @PatchMapping("/spaces/{baseId}/status")
    public AdminDataService.ToolDataSpaceRow updateStatus(
            @PathVariable long baseId,
            @RequestBody StatusRequest body,
            Principal principal,
            HttpServletRequest request
    ) {
        return dataService.updateToolDataSpaceStatus(baseId, body != null && body.enabledValue(), adminPhone(principal), request);
    }

    @GetMapping("/audits")
    public PageResult<AdminDataService.ToolDataAuditRow> audits(
            @RequestParam(required = false) Long baseId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return dataService.toolDataAudits(baseId, page, size);
    }

    private String adminPhone(Principal principal) {
        return principal == null ? null : principal.getName();
    }

    public record StatusRequest(Boolean enabled) {
        boolean enabledValue() {
            return Boolean.TRUE.equals(enabled);
        }
    }
}
