package com.tdem.logistica.repository;

import com.tdem.logistica.entity.Requerimiento;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface RequerimientoRepository extends RepositorioBase<Requerimiento, UUID> {

    /** Bloquea el REQ hasta el commit; llamar antes de leerlo (decidir y retirar no se cruzan, DEC-L135). */
    @Query(value = "select r.status from requerimiento r where r.request_id = :id for update", nativeQuery = true)
    String bloquear(UUID id);

    @Query(value = "select r.status from requerimiento r where r.request_id = "
            + "(select a.entity_id from aprobacion a where a.approval_id = :approvalId) for update", nativeQuery = true)
    String bloquearPorAprobacion(UUID approvalId);

    @Query("select r from Requerimiento r " +
            "join fetch r.empresa join fetch r.ceco c join fetch c.empresa " +
            "left join fetch r.requester " +
            "where r.requester.userId = :requesterId order by r.createdAt desc")
    List<Requerimiento> findByRequester(UUID requesterId);

    @Query("select r from Requerimiento r " +
            "join fetch r.empresa join fetch r.ceco c join fetch c.empresa " +
            "left join fetch r.requester " +
            "order by r.createdAt desc")
    List<Requerimiento> findAllConDetalle();

    @Query("select r from Requerimiento r " +
            "join fetch r.empresa join fetch r.ceco c join fetch c.empresa " +
            "left join fetch r.requester " +
            "where r.requestId in :ids")
    List<Requerimiento> findByIdsConDetalle(List<UUID> ids);

    @Query("select r from Requerimiento r " +
            "join fetch r.empresa join fetch r.ceco c join fetch c.empresa " +
            "left join fetch r.requester " +
            "where r.status = :status order by r.createdAt")
    List<Requerimiento> findByStatusConDetalle(String status);

    @Query("select r from Requerimiento r " +
            "join fetch r.empresa join fetch r.ceco c join fetch c.empresa " +
            "left join fetch r.requester " +
            "where r.status in :statuses order by r.createdAt")
    List<Requerimiento> findByStatusInConDetalle(List<String> statuses);
}
