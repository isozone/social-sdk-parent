package cn.net.rjnetwork.xianyu.manager;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@ComponentScan(basePackages = {
        "cn.net.rjnetwork.xianyu.manager",
        "cn.net.rjnetwork.xianyu.captcha",
        "cn.net.rjnetwork.xianyu.chrome",
        "cn.net.rjnetwork.xianyu.proxy"
})
@EnableScheduling
@EnableAsync
@EnableCaching
public class XianyuManagerApplication {

    /**
     * 业务时间默认时区。
     * <p>线上宿主机为 Etc/UTC，而 RDS 的 time_zone=Asia/Shanghai 且 JDBC 串声明
     * serverTimezone=Asia/Shanghai：若沿用 JVM 默认时区，{@code LocalDateTime.now()}
     * 会写入 UTC，而带 DEFAULT CURRENT_TIMESTAMP 的列由数据库写北京时间，
     * 同一张表出现两套时钟，表现为所有时间比业务预期少 8 小时。</p>
     * <p>因此在任何 Bean 初始化之前显式钉死时区，使正确性不依赖部署机配置；
     * 仍可通过环境变量 {@code XIANYU_TZ} 覆盖（如海外部署）。</p>
     */
    private static final String DEFAULT_ZONE = System.getenv().getOrDefault("XIANYU_TZ", "Asia/Shanghai");

    public static void main(String[] args) {
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(DEFAULT_ZONE));
        SpringApplication.run(XianyuManagerApplication.class, args);
    }
}
