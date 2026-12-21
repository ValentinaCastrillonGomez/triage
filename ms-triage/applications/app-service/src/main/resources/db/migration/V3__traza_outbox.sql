-- Contexto de trazado W3C (traceparent) de la operación que originó el evento.
-- El relay lo envía como header de Kafka para continuar la traza en los consumidores.
ALTER TABLE outbox_eventos ADD COLUMN traceparent VARCHAR(55);
