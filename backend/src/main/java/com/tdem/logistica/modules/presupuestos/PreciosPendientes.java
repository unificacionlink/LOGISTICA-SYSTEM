package com.tdem.logistica.modules.presupuestos;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Partidas aprobadas sin precio de venta (DEC-L133): toman el primer precio que se
 * registre para la empresa del presupuesto y desde ahi quedan congeladas. Las que ya
 * tenian precio no cambian.
 */
@Service
public class PreciosPendientes {

    private final JdbcTemplate jdbc;
    private final HojaPyc hojaPyc;

    public PreciosPendientes(JdbcTemplate jdbc, HojaPyc hojaPyc) {
        this.jdbc = jdbc;
        this.hojaPyc = hojaPyc;
    }

    /** Corre en la transaccion que registra el precio. */
    @Transactional
    public void completar(UUID companyId, UUID productId, BigDecimal precio) {
        record Completada(UUID budgetId, UUID versionId) {
        }
        jdbc.query("""
                update presupuesto_version_linea vl set sale_price = ?
                from presupuesto b
                join periodo_presupuestal pp on pp.budget_period_id = b.budget_period_id
                join ceco c on c.ceco_id = pp.ceco_id
                where vl.budget_version_id = b.current_version_id and vl.product_id = ? and vl.sale_price is null
                  and c.company_id = ? and b.status <> 'ANULADO'
                returning b.budget_id, vl.budget_version_id""",
                (rs, i) -> new Completada(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)),
                precio, productId, companyId)
                .forEach(v -> hojaPyc.encolarActualizacion(v.budgetId(), v.versionId()));
    }
}
