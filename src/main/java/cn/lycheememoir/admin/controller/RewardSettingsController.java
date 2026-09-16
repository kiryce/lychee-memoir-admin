package cn.lycheememoir.admin.controller;
import cn.lycheememoir.admin.service.RewardSettingsService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import java.security.Principal;
@Controller
public class RewardSettingsController {
    private final RewardSettingsService service;
    public RewardSettingsController(RewardSettingsService service){this.service=service;}
    @GetMapping("/billing/reward-settings")
    public String page(Model model){model.addAttribute("settings",service.current());model.addAttribute("audit",service.audit());model.addAttribute("batches",service.batches());return "reward-settings";}
    @PostMapping("/billing/reward-settings")
    public String save(@RequestParam int registrationBonus,@RequestParam int dailyLoginReward,@RequestParam long version,Principal principal,RedirectAttributes flash){
        try {service.update(registrationBonus,dailyLoginReward,version,principal.getName());flash.addFlashAttribute("message","奖励配置已生效；今日已领取奖励和历史流水不变。");}
        catch(IllegalArgumentException e){flash.addFlashAttribute("error",e.getMessage());}
        return "redirect:/billing/reward-settings";
    }
}
