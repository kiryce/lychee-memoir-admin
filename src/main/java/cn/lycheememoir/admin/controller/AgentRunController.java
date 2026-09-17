package cn.lycheememoir.admin.controller;
import cn.lycheememoir.admin.service.AgentRunAdminService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
@Controller
public class AgentRunController {
    private final AgentRunAdminService service;
    public AgentRunController(AgentRunAdminService service){this.service=service;}
    @GetMapping("/agent-runs")
    public String list(@RequestParam(defaultValue="") String user,@RequestParam(defaultValue="") String workspace,
      @RequestParam(defaultValue="") String engine,@RequestParam(defaultValue="") String model,@RequestParam(defaultValue="") String status,
      @RequestParam(defaultValue="") String from,@RequestParam(defaultValue="") String to,@RequestParam(defaultValue="0") int page,
      @RequestParam(defaultValue="25") int size,Model view){
        try{view.addAttribute("runs",service.list(user,workspace,engine,model,status,from,to,page,size));}
        catch(java.time.format.DateTimeParseException e){throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,"时间格式错误");}
        view.addAttribute("filters",Map.of("user",user,"workspace",workspace,"engine",engine,"model",model,"status",status,"from",from,"to",to));return "agent-runs";
    }
    @GetMapping("/agent-runs/{id}")
    public String detail(@PathVariable String id,Model view){view.addAttribute("run",service.detail(id));view.addAttribute("images",service.images(id));view.addAttribute("sandboxes",service.sandboxes(id));var ops=service.operations(id);view.addAttribute("operations",ops);view.addAttribute("toolFailures",ops.isEmpty()?"未采集":ops.stream().filter(o->"TOOL".equals(o.get("kind")) && "FAILED".equals(o.get("status"))).count());view.addAttribute("modelFailures",ops.isEmpty()?"未采集":ops.stream().filter(o->"MODEL".equals(o.get("kind")) && "FAILED".equals(o.get("status"))).count());return "agent-run-detail";}
}
