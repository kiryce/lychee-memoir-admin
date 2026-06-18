package cn.lycheememoir.admin;

import cn.lycheememoir.admin.config.AdminProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableAsync;

@SpringBootApplication
@EnableConfigurationProperties(AdminProperties.class)
@EnableAsync
public class LycheeMemoirAdminApplication {

    public static void main(String[] args) {
        SpringApplication.run(LycheeMemoirAdminApplication.class, args);
    }
}
