package com.mes.dashboard.config;

import org.apache.kafka.common.TopicPartition;
import org.springframework.boot.autoconfigure.kafka.ConcurrentKafkaListenerContainerFactoryConfigurer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/**
 * Kafka 消费失败处理：重试 + 死信队列（DLQ）。
 *
 * <p>原来的两个消费者在 {@code catch (Exception)} 里只打日志就正常返回，
 * Spring Kafka 认为处理成功 → 提交 offset → 消息被永久丢弃。
 * 一次瞬时的数据库抖动就会让设备状态/告警记录静默丢失且无法补数。</p>
 *
 * <p>现在的策略：</p>
 * <ul>
 *   <li>监听器把异常抛出去（不再吞异常）；</li>
 *   <li>本 ErrorHandler 先做 2 次间隔 1 秒重试，仍失败（含消息体非法 JSON 的情况）
 *       后投递到 {@code <原topic>.DLT} 并提交 offset，不再卡住分区；</li>
 * </ul>
 *
 * <p>死信统一投递到 DLT 的 0 号分区：Broker 自动建 DLT 时的分区数由 broker 默认值决定，
 * 不保证与源 topic 一致，按源分区投递可能因分区不存在而失败。</p>
 */
@Configuration
public class KafkaErrorHandlerConfig {

    /** 死信 topic 后缀 */
    public static final String DLT_SUFFIX = ".DLT";

    @Bean
    public DefaultErrorHandler kafkaDefaultErrorHandler(KafkaTemplate<Object, Object> kafkaTemplate) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(kafkaTemplate,
                (record, ex) -> new TopicPartition(record.topic() + DLT_SUFFIX, 0));
        // 间隔 1s 重试 2 次
        DefaultErrorHandler errorHandler = new DefaultErrorHandler(recoverer, new FixedBackOff(1000L, 2L));
        // 恢复（进死信）后提交 offset，避免同一条消息被反复处理
        errorHandler.setCommitRecovered(true);
        return errorHandler;
    }

    @Bean
    @SuppressWarnings({"unchecked", "rawtypes"})
    public ConcurrentKafkaListenerContainerFactory<String, String> kafkaListenerContainerFactory(
            ConcurrentKafkaListenerContainerFactoryConfigurer configurer,
            ConsumerFactory consumerFactory,
            DefaultErrorHandler kafkaDefaultErrorHandler) {
        // Spring Boot 3.2 的 Configurer.configure() 只接受原始类型，泛型参数化类型会编译失败
        ConcurrentKafkaListenerContainerFactory factory = new ConcurrentKafkaListenerContainerFactory();
        configurer.configure(factory, consumerFactory);
        factory.setCommonErrorHandler(kafkaDefaultErrorHandler);
        return factory;
    }
}