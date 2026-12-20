package com.aftersales.care.infrastructure.persistence;

import static com.aftersales.care.domain.shared.Identifiers.id;

import com.aftersales.care.application.catalog.KnowledgeRepository;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 保存内部知识文本，并从新的搜索结果中排除已经撤回的条目。 */
@Repository
@RequiredArgsConstructor
public class JdbcKnowledgeRepository implements KnowledgeRepository {
    private final JdbcTemplate db;

    /** 从最近添加的资料开始，最多读取 200 条尚未撤回的内部知识。 */
    public List<Map<String, Object>> entries() {
        return db.queryForList(
                "select id,title,body from enterprise_knowledge where retired is null order by created desc limit 200");
    }

    /** 为每条新资料生成唯一编号，方便从助手回答中的引用找到原文。 */
    public void add(String title, String body, String author) {
        db.update(
                "insert into enterprise_knowledge(id,title,body,author,created) values(?,?,?,?,?)",
                id(),
                title,
                body,
                author,
                System.currentTimeMillis());
    }

    /** 只撤回仍然可用的条目，同时记下撤回人和撤回时间。 */
    public boolean retire(String id, String actor) {
        return db.update(
                        "update enterprise_knowledge set retired=?,retired_by=? where id=? and retired is null",
                        System.currentTimeMillis(),
                        actor,
                        id)
                == 1;
    }
}
