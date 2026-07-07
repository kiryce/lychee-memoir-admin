package cn.lycheememoir.admin.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;

class AdminDataServiceSqlPartsTests {

    @Test
    void appendedClausesDoNotTouchFollowingSqlFragments() throws Exception {
        Class<?> sqlPartsClass = Class.forName("cn.lycheememoir.admin.service.AdminDataService$SqlParts");
        Constructor<?> constructor = sqlPartsClass.getDeclaredConstructor(String.class);
        constructor.setAccessible(true);
        Object parts = constructor.newInstance("from public.user_behavior_event e where 1 = 1");

        Method add = sqlPartsClass.getDeclaredMethod("add", String.class, Object[].class);
        add.setAccessible(true);
        add.invoke(parts, "and e.occurred_at >= ?", new Object[]{"2026-07-01"});
        add.invoke(parts, "and e.occurred_at < ?", new Object[]{"2026-07-08"});

        Field fromWhere = sqlPartsClass.getDeclaredField("fromWhere");
        fromWhere.setAccessible(true);
        String sql = fromWhere.get(parts) + "group by occurred_at::date";

        assertThat(sql).contains("?\ngroup by occurred_at::date");
        assertThat(sql).doesNotContain("?group by");
    }
}
