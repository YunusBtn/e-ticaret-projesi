
-- NE İŞE YARAR?  Mesajı doğuran HTTP isteğinin takip numarasını (requestId) outbox satırında saklar.
-- HANGİ SORUN?   requestId thread'e bağlı MDC'de duruyor; istek bitince siliniyor, consumer log'unda görünmüyordu.
-- KİM KULLANIR?  OutboxWriter yazar, OutboxRelay okuyup mesajın header'ına koyar.
--
-- NOT NULL değil: zamanlanmış işlerin (OrderTimeoutJob) ürettiği mesajlarda HTTP isteği yoktur.
-- 64: RequestIdFilter en fazla 64 karakter kabul ediyor.
ALTER TABLE trendyol.outbox_events ADD COLUMN request_id VARCHAR(64);