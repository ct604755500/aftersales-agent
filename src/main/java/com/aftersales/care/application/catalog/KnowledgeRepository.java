package com.aftersales.care.application.catalog;

import java.util.*;

/** 管理内部问答可引用的资料。撤回资料时保留原编号和操作记录。 */
public interface KnowledgeRepository {
    /** 撤回一条内部资料，后续搜索不再返回它。 */
    boolean retire(String id, String actor);

    /** 读取可引用的内部资料。调用前需要核对用户是否属于内部人员。 */
    List<Map<String, Object>> entries();

    /** 保存一条新资料，分配独立编号，保持已有引用不变。 */
    void add(String title, String body, String author);
}
