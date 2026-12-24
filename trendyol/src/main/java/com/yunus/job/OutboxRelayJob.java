package com.yunus.job;

import com.yunus.outbox.OutboxRelay;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor(onConstructor = @__(@Autowired))
public class OutboxRelayJob {


    private final OutboxRelay outboxRelay;

    @Scheduled(fixedDelayString = "${app.outbox.relay-interval}")
    public void publishPending() {
        int ulasan;
        do {
            ulasan = outboxRelay.publishBatch();
        } while (ulasan == outboxRelay.BATCH_SIZE);
    }


}
