package com.aftersales.care.infrastructure.persistence;

import static com.aftersales.care.domain.shared.BusinessRules.check;
import static com.aftersales.care.domain.shared.Identifiers.id;

import com.aftersales.care.application.model.ModelForm;
import com.aftersales.care.application.model.ModelRepository;
import com.aftersales.care.domain.identity.Actor;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 把密钥与所属账号、供应商和可用模型关联保存，页面查询不会读出密钥内容。 */
@Repository
@RequiredArgsConstructor
public class JdbcModelRepository implements ModelRepository {
    private final JdbcTemplate db;

    /** 检查是否保存过密钥，即使已经停用也算。只要仍有密文，就不能在原主密钥丢失时直接生成新密钥。 */
    @Override
    public boolean hasCredentials() {
        return db.queryForObject("select count(*) from credential", Integer.class) > 0;
    }

    /** 只列出该用户名下的模型名称、服务地址、单价和累计用量上限。 */
    @Override
    public List<Map<String, Object>> profiles(Actor actor) {
        return db.queryForList("select * from model_profile where owner_name=?", actor.name());
    }

    /** 查询密钥的名称、供应商、授权模型、有效期和可用状态。过期后即使没有手动停用也显示不可用。 */
    @Override
    public List<Map<String, Object>> credentials(Actor actor) {
        return db.queryForList(
                "select id,label,host,model_ref,expires_at,(active and (expires_at is null or expires_at>?)) as active from credential where owner_name=?",
                System.currentTimeMillis(),
                actor.name());
    }

    /** 把模型及其输入、输出单价保存为一条新配置，保留旧账单使用的原配置。 */
    @Override
    public void create(Actor actor, ModelForm m) {
        db.update(
                "insert into model_profile values(?,?,?,?,?,?,?)",
                id(),
                actor.name(),
                m.host(),
                m.model(),
                m.priceIn(),
                m.priceOut(),
                m.quota());
    }

    /** 保存加密后的密钥。指定模型时，先确认它属于当前用户并且使用同一个供应商。 */
    @Override
    public void save(
            String ref,
            Actor actor,
            String label,
            String host,
            String ciphertext,
            String modelRef,
            Long expiresAt) {
        if (modelRef != null)
            check(
                    db.queryForObject(
                                    "select count(*) from model_profile where id=? and host=? and owner_name=?",
                                    Integer.class,
                                    modelRef,
                                    host,
                                    actor.name())
                            == 1,
                    "模型与密钥归属不符");
        db.update(
                "insert into credential(id,owner_name,label,host,ciphertext,active,model_ref,expires_at) values(?,?,?,?,?,true,?,?)",
                ref,
                actor.name(),
                label,
                host,
                ciphertext,
                modelRef,
                expiresAt);
    }

    /** 同时核对密钥编号和所属账号，防止用户停用别人的密钥。 */
    @Override
    public boolean disable(Actor actor, String key) {
        return db.update(
                        "update credential set active=false where id=? and owner_name=?",
                        key,
                        actor.name())
                == 1;
    }

    /** 检查模型和密钥是否属于当前用户，核对供应商、指定模型、启用状态及有效期。返回的密文只供服务端调用模型。 */
    @Override
    public Map<String, Object> authorized(Actor a, String profile, String ref) {
        List<Map<String, Object>> found =
                db.queryForList(
"""
select p.*,k.ciphertext from model_profile p join credential k on k.host=p.host and k.owner_name=p.owner_name
where p.id=? and p.owner_name=? and k.id=? and k.active=true and (k.model_ref is null or k.model_ref=p.id) and (k.expires_at is null or k.expires_at>?)
""",
                        profile,
                        a.name(),
                        ref,
                        System.currentTimeMillis());
        check(!found.isEmpty(), "请检查模型与密钥的授权关系");
        return found.getFirst();
    }

    /** 再次调用模型前，检查密钥现在是否仍启用且未过期。 */
    @Override
    public boolean active(String ref) {
        return db.queryForObject(
                        "select count(*) from credential where id=? and active=true and (expires_at is null or expires_at>?)",
                        Integer.class,
                        ref,
                        System.currentTimeMillis())
                == 1;
    }
}
