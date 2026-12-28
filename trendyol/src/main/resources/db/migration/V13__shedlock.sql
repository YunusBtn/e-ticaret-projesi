CREATE TABLE trendyol.shedlock
(
    name       VARCHAR(64)  NOT NULL PRIMARY KEY, -- işin adı: @SchedulerLock(name = ...)
    lock_until TIMESTAMP    NOT NULL,             -- kilit bu saate kadar dolu
    locked_at  TIMESTAMP    NOT NULL,             -- ne zaman alındı
    locked_by  VARCHAR(255) NOT NULL              -- hangi kopya aldı (bilgisayar adı)
);