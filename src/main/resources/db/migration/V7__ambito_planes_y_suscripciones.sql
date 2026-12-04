-- El ámbito histórico (0) también es obligatorio en las referencias compuestas.
ALTER TABLE plan_suscripcion
  ADD COLUMN tenant_id BIGINT,
  ADD COLUMN subscription_scope BIGINT GENERATED ALWAYS AS (COALESCE(tenant_id, 0)) STORED,
  ADD CONSTRAINT uq_plan_subscription_scope UNIQUE (idPlan, subscription_scope),
  ADD INDEX ix_plan_tenant_active (tenant_id, activo, idPlan),
  ADD CONSTRAINT fk_plan_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id),
  ADD CONSTRAINT ck_plan_tenant_terms CHECK (
    tenant_id IS NULL OR (tenant_id > 0 AND precio_mensual >= 0 AND duracion_dias BETWEEN 1 AND 3650)
  );

ALTER TABLE suscripcion
  MODIFY COLUMN precio_pagado INT NULL,
  ADD COLUMN tenant_id BIGINT,
  ADD COLUMN importe_contratado BIGINT,
  ADD COLUMN incluye_clases_contratado BIT,
  ADD COLUMN subscription_scope BIGINT GENERATED ALWAYS AS (COALESCE(tenant_id, 0)) STORED,
  ADD COLUMN cliente_activo INT
    GENERATED ALWAYS AS (IF(tenant_id IS NOT NULL AND estado = 'ACTIVA', idCliente, NULL)) STORED,
  ADD CONSTRAINT uq_suscripcion_tenant_cliente_activo UNIQUE (tenant_id, cliente_activo),
  ADD INDEX ix_suscripcion_tenant_cliente (tenant_id, idCliente, idSuscripcion),
  ADD CONSTRAINT fk_suscripcion_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id),
  ADD CONSTRAINT fk_suscripcion_cliente_scope FOREIGN KEY (idCliente, subscription_scope)
    REFERENCES cliente (idCliente, enrollment_scope),
  ADD CONSTRAINT fk_suscripcion_plan_scope FOREIGN KEY (idPlan, subscription_scope)
    REFERENCES plan_suscripcion (idPlan, subscription_scope),
  ADD CONSTRAINT ck_suscripcion_tenant_contract CHECK (
    (tenant_id IS NULL AND precio_pagado IS NOT NULL AND importe_contratado IS NULL AND incluye_clases_contratado IS NULL)
    OR (tenant_id IS NOT NULL AND tenant_id > 0 AND precio_pagado IS NULL
        AND importe_contratado IS NOT NULL AND importe_contratado >= 0 AND incluye_clases_contratado IS NOT NULL
        AND fecha_fin > fecha_inicio AND estado IN ('ACTIVA','CANCELADA','VENCIDA'))
  );
