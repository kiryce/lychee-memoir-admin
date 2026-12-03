package cn.lycheememoir.admin.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.time.LocalDateTime;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@EnabledIfEnvironmentVariable(named="AHA_RELAUNCH_TEST_DB_URL",matches=".+")
class WebsiteOperationsPostgresTests {
    @DynamicPropertySource static void database(DynamicPropertyRegistry r) {
        String url=System.getenv("AHA_RELAUNCH_TEST_DB_URL");
        if(!url.matches("jdbc:postgresql://[^?]+/aha_website_relaunch_[a-zA-Z0-9_]+"))throw new IllegalArgumentException("Use a disposable relaunch database");
        r.add("spring.datasource.url",()->url);
        r.add("spring.datasource.username",()->System.getenv("AHA_TEST_DB_USER"));
        r.add("spring.datasource.password",()->System.getenv().getOrDefault("AHA_TEST_DB_PASSWORD",""));
    }
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;

    @Test void siteConfigIsAuthenticatedValidatedVersionedAndAudited() throws Exception {
        mvc.perform(get("/site-config")).andExpect(status().is3xxRedirection());
        mvc.perform(get("/site-config").with(user("test-admin"))).andExpect(status().isOk()).andExpect(content().string(containsString("充值档位")));
        long v=db.queryForObject("SELECT version FROM site_config WHERE id=1",Long.class);
        String data=db.queryForObject("SELECT data::text FROM site_config WHERE id=1",String.class);
        mvc.perform(post("/site-config").with(user("test-admin")).param("config",data).param("version",String.valueOf(v))).andExpect(status().isForbidden());
        mvc.perform(post("/site-config").with(user("test-admin")).with(csrf()).param("config","{}").param("version",String.valueOf(v)))
                .andExpect(flash().attributeExists("error"));
        mvc.perform(post("/site-config").with(user("test-admin")).with(csrf()).param("config",data).param("version",String.valueOf(v)))
                .andExpect(flash().attributeExists("message"));
        mvc.perform(post("/site-config").with(user("test-admin")).with(csrf()).param("config",data).param("version",String.valueOf(v)))
                .andExpect(flash().attributeExists("error"));
        assertThat(db.queryForObject("SELECT count(*) FROM admin_audit_log WHERE actor_phone='test-admin' AND action='UPDATE_SITE_CONFIG'",Long.class)).isPositive();
    }

    @Test void courseEditorPersistsGatedLinkAndCanHideCourse() throws Exception {
        String title="测试课程-"+UUID.randomUUID();
        mvc.perform(get("/village-courses").with(user("admin"))).andExpect(status().isOk()).andExpect(content().string(containsString("新增课程")));
        var request=post("/village-courses").with(user("admin")).with(csrf()).param("title",title).param("summary","简介").param("level","3")
                .param("difficulty","ADVANCED").param("format","VIDEO").param("delivery","LOGIN_REQUIRED_LINK")
                .param("categories","写作,视频").param("url","https://example.com/member-course").param("enabled","true");
        mvc.perform(request).andExpect(flash().attributeExists("message"));
        long id=db.queryForObject("SELECT id FROM village_course WHERE title=?",Long.class,title);
        mvc.perform(get("/village-courses").param("edit",String.valueOf(id)).with(user("admin"))).andExpect(status().isOk())
                .andExpect(content().string(containsString("example.com/member-course")));
        mvc.perform(post("/village-courses").with(user("admin")).with(csrf()).param("id",String.valueOf(id)).param("version","0")
                .param("title",title).param("summary","简介").param("level","3").param("difficulty","ADVANCED").param("format","VIDEO")
                .param("delivery","DIRECT_LINK").param("url","https://example.com/lesson")).andExpect(flash().attributeExists("message"));
        assertThat(db.queryForObject("SELECT enabled FROM village_course WHERE id=?",Boolean.class,id)).isFalse();
    }

    @Test void scheduleUsesBeijingTimeAndEarlyRevealRequiresCutoff() throws Exception {
        long id=db.queryForObject("INSERT INTO activity_config(public_id) VALUES (?) RETURNING id",Long.class,"admin-"+UUID.randomUUID().toString().substring(0,12));
        var base="/activities/"+id;
        var cutoff=LocalDateTime.now(java.time.ZoneId.of("Asia/Shanghai")).plusDays(1).withNano(0);
        mvc.perform(post(base+"/schedule").with(user("admin")).with(csrf()).param("cutoff",cutoff.toString()).param("reveal",cutoff.plusHours(1).toString())
                .param("closes",cutoff.plusDays(1).toString()).param("votes","3").param("selfVote","true")).andExpect(flash().attributeExists("message"));
        assertThat(db.queryForObject("SELECT submission_deadline AT TIME ZONE 'Asia/Shanghai' FROM activity_config WHERE id=?",LocalDateTime.class,id)).isEqualTo(cutoff);
        mvc.perform(get(base).with(user("admin"))).andExpect(status().isOk()).andExpect(content().string(containsString("提前公开")));
        mvc.perform(post(base+"/reveal").with(user("admin")).with(csrf())).andExpect(flash().attributeExists("error"));
        db.update("UPDATE activity_config SET submission_deadline=now()-interval '1 minute' WHERE id=?",id);
        mvc.perform(post(base+"/reveal").with(user("admin")).with(csrf())).andExpect(flash().attributeExists("message"));
        assertThat(db.queryForObject("SELECT voting_enabled AND is_publicly_revealed FROM activity_config WHERE id=?",Boolean.class,id)).isTrue();
    }
}
