package cn.net.rjnetwork.xianyu.manager.common;

import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;
import org.apache.ibatis.type.MappedJdbcTypes;
import org.apache.ibatis.type.MappedTypes;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * 敏感字段「落库加密 / 读取解密」的 MyBatis 类型处理器。
 *
 * <p>用法：实体字段加
 * {@code @TableField(typeHandler = EncryptedFieldTypeHandler.class)}，
 * 并在 {@code @TableName} 上开启 {@code autoResultMap = true}（否则 SELECT 不会走本处理器）。</p>
 *
 * <p>存储协议：密文统一带 {@value #PREFIX} 前缀（如 {@code enc:v1:Base64(iv+cipher)}）。
 * 这样带来两个好处：</p>
 * <ol>
 *   <li><b>历史数据零迁移</b>：没有前缀的旧明文行读出来原样返回，写回时才加密；</li>
 *   <li><b>幂等</b>：已经带前缀的值再次写入不会二次加密（例如从库读出密文直接回写）。</li>
 * </ol>
 *
 * <p>降级策略：Spring 容器还没初始化完（{@link CryptoUtil#instance()} 为 null）时，
 * 读写一律按明文透传，绝不因为加密组件未就绪让启动流程炸掉。</p>
 */
@MappedTypes(String.class)
@MappedJdbcTypes({JdbcType.VARCHAR, JdbcType.LONGVARCHAR, JdbcType.CLOB})
public class EncryptedFieldTypeHandler extends BaseTypeHandler<String> {

    /** 密文前缀：改版本号即可平滑换算法（enc:v2:... 由新处理器识别） */
    public static final String PREFIX = "enc:v1:";

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, String parameter, JdbcType jdbcType)
            throws SQLException {
        ps.setString(i, encryptValue(parameter));
    }

    @Override
    public String getNullableResult(ResultSet rs, String columnName) throws SQLException {
        return decryptValue(rs.getString(columnName));
    }

    @Override
    public String getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        return decryptValue(rs.getString(columnIndex));
    }

    @Override
    public String getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        return decryptValue(cs.getString(columnIndex));
    }

    /** 加密（幂等）：空值 / 已加密值原样返回；容器未就绪时降级明文。 */
    public static String encryptValue(String plain) {
        if (plain == null || plain.isEmpty() || plain.startsWith(PREFIX)) {
            return plain;
        }
        CryptoUtil crypto = CryptoUtil.instance();
        if (crypto == null) {
            return plain;
        }
        return PREFIX + crypto.encrypt(plain);
    }

    /** 解密：无前缀视为历史明文原样返回；解密失败也原样返回，避免把可用数据变成不可用。 */
    public static String decryptValue(String stored) {
        if (stored == null || !stored.startsWith(PREFIX)) {
            return stored;
        }
        CryptoUtil crypto = CryptoUtil.instance();
        if (crypto == null) {
            return stored;
        }
        return crypto.decrypt(stored.substring(PREFIX.length()));
    }
}
