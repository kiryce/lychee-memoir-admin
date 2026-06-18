package cn.lycheememoir.admin.auth;

import cn.lycheememoir.admin.config.AdminProperties;
import com.aliyun.dysmsapi20170525.Client;
import com.aliyun.dysmsapi20170525.models.SendSmsRequest;
import com.aliyun.dysmsapi20170525.models.SendSmsResponse;
import com.aliyun.dysmsapi20170525.models.SendSmsResponseBody;
import com.aliyun.teaopenapi.models.Config;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class AliyunSmsService {

    private static final Logger log = LoggerFactory.getLogger(AliyunSmsService.class);

    private final AdminProperties properties;
    private final Client client;

    public AliyunSmsService(AdminProperties properties) throws Exception {
        this.properties = properties;
        AdminProperties.Sms sms = properties.sms();
        if (!sms.enabled()) {
            this.client = null;
            return;
        }
        Config config = new Config()
                .setAccessKeyId(required(sms.aliyunAccessKeyId(), "ALIYUN_SMS_ACCESS_KEY_ID"))
                .setAccessKeySecret(required(sms.aliyunAccessKeySecret(), "ALIYUN_SMS_ACCESS_KEY_SECRET"));
        config.endpoint = sms.resolvedEndpoint();
        this.client = new Client(config);
    }

    public void sendCode(String phone, String code) {
        AdminProperties.Sms sms = properties.sms();
        if (!sms.enabled()) {
            log.warn("Admin SMS disabled. phone={}, code={}", masked(phone), code);
            return;
        }
        SendSmsRequest request = new SendSmsRequest()
                .setPhoneNumbers(phone)
                .setSignName(required(sms.signName(), "SMS_SIGN_NAME"))
                .setTemplateCode(required(sms.templateCode(), "SMS_TEMPLATE_CODE"))
                .setTemplateParam("{\"code\":\"" + code + "\"}");
        try {
            SendSmsResponse response = client.sendSms(request);
            SendSmsResponseBody body = response.getBody();
            String resultCode = body == null ? null : body.getCode();
            if (!"OK".equalsIgnoreCase(resultCode)) {
                String message = body == null ? "短信服务无响应" : body.getMessage();
                throw new IllegalStateException("短信发送失败：" + message);
            }
            log.info("Admin SMS sent. phone={}, bizId={}", masked(phone), body.getBizId());
        } catch (Exception ex) {
            log.warn("Admin SMS send failed. phone={}, error={}", masked(phone), ex.getMessage());
            throw new IllegalStateException("短信服务暂时不可用，请稍后重试");
        }
    }

    private String required(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " 未配置");
        }
        return value.trim();
    }

    private String masked(String phone) {
        if (phone == null || phone.length() < 7) {
            return "***";
        }
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }
}
