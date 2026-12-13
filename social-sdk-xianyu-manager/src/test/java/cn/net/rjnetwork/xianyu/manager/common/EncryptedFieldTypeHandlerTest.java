package cn.net.rjnetwork.xianyu.manager.common;

import cn.net.rjnetwork.xianyu.manager.account.model.XianyuAccount;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableFieldInfo;
import com.baomidou.mybatisplus.core.metadata.TableInfo;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 敏感字段加密的单元测试 —— 覆盖三件事：
 * <ol>
 *   <li>加解密往返、幂等、历史明文兼容；</li>
 *   <li>MyBatis-Plus 生成的 INSERT / UPDATE 语句确实带上了 TypeHandler（否则写入是明文）；</li>
 *   <li>实体开启了 autoResultMap（否则 SELECT 不会解密）。</li>
 * </ol>
 */
class EncryptedFieldTypeHandlerTest {

    private static final String PLAIN_COOKIE = "cookie2=abc123; unb=2200000001; _m_h5_tk=deadbeef";

    @BeforeEach
    void setUp() {
        // 构造即注册静态实例，模拟 Spring 容器初始化
        new CryptoUtil("unit-test-secret");
    }

    @Test
    void encrypt_thenDecrypt_returnsOriginal() {
        String stored = EncryptedFieldTypeHandler.encryptValue(PLAIN_COOKIE);

        assertTrue(stored.startsWith(EncryptedFieldTypeHandler.PREFIX), "密文必须带版本前缀");
        assertFalse(stored.contains(PLAIN_COOKIE), "库里不能出现明文");
        assertEquals(PLAIN_COOKIE, EncryptedFieldTypeHandler.decryptValue(stored));
    }

    @Test
    void encrypt_isIdempotent_forAlreadyEncryptedValue() {
        String once = EncryptedFieldTypeHandler.encryptValue(PLAIN_COOKIE);
        String twice = EncryptedFieldTypeHandler.encryptValue(once);

        assertEquals(once, twice, "已加密的值不能二次加密");
        assertEquals(PLAIN_COOKIE, EncryptedFieldTypeHandler.decryptValue(twice));
    }

    @Test
    void decrypt_passesThroughLegacyPlaintext() {
        // 升级前落库的历史明文没有前缀，必须原样可用，否则老账号全部失效
        assertEquals(PLAIN_COOKIE, EncryptedFieldTypeHandler.decryptValue(PLAIN_COOKIE));
    }

    @Test
    void nullAndEmpty_arePreserved() {
        assertEquals(null, EncryptedFieldTypeHandler.encryptValue(null));
        assertEquals(null, EncryptedFieldTypeHandler.decryptValue(null));
        assertEquals("", EncryptedFieldTypeHandler.encryptValue(""));
        assertEquals("", EncryptedFieldTypeHandler.decryptValue(""));
    }

    @Test
    void degradesToPlaintext_whenCryptoNotReady() throws Exception {
        Field instance = CryptoUtil.class.getDeclaredField("INSTANCE");
        instance.setAccessible(true);
        Object backup = instance.get(null);
        try {
            instance.set(null, null);
            // 容器未就绪时不能抛异常，否则启动期写库直接失败
            assertEquals(PLAIN_COOKIE, EncryptedFieldTypeHandler.encryptValue(PLAIN_COOKIE));
            assertEquals(PLAIN_COOKIE, EncryptedFieldTypeHandler.decryptValue(PLAIN_COOKIE));
        } finally {
            instance.set(null, backup);
        }
    }

    @Test
    void mybatisPlusSql_includesTypeHandler_forSensitiveColumns() {
        TableInfo tableInfo = TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), XianyuAccount.class);

        assertTrue(tableInfo.isAutoInitResultMap(), "实体必须开启 autoResultMap，否则 SELECT 不解密");
        assertNotNull(tableInfo.getResultMap(), "autoResultMap 应生成 resultMap");

        for (String property : new String[]{"cookieHeader", "cookiesJson", "imCookieHeader", "imAccessToken"}) {
            TableFieldInfo field = tableInfo.getFieldList().stream()
                    .filter(f -> property.equals(f.getProperty()))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("实体缺少字段 " + property));

            assertTrue(field.getInsertSqlProperty("et.").contains("typeHandler"),
                    "INSERT 语句必须带 typeHandler：" + property);
            assertTrue(field.getSqlSet("et.").contains("typeHandler"),
                    "UPDATE 语句必须带 typeHandler：" + property);
        }
    }
}
