package com.tdem.logistica.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "requerimiento_item")
@Getter
@Setter
@NoArgsConstructor
public class RequerimientoItem {

    @Id
    @Column(name = "request_item_id")
    private UUID requestItemId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "request_id", nullable = false)
    private Requerimiento requerimiento;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id", nullable = false)
    private Producto producto;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "variant_id")
    private ProductoVariante variante;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "uom_id", nullable = false)
    private UnidadMedida uom;

    @Column(name = "qty_requested", nullable = false)
    private BigDecimal qtyRequested;

    @Column(name = "technical_requirement")
    private String technicalRequirement;

    @Column(name = "observation")
    private String observation;

    /** DEC-L054: unidades sugeridas para la caja chica del proyecto (no apartan stock al aprobar). */
    @Column(name = "petty_cash_qty", nullable = false)
    private BigDecimal pettyCashQty = BigDecimal.ZERO;

    /** DEC-L105: precio de venta interno (sin IGV) de la empresa del REQ, congelado al enviar. */
    @Column(name = "unit_value_snapshot")
    private BigDecimal unitValueSnapshot;
}
