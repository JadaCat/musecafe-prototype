package com.musecafe.middleware.data;

import com.musecafe.common.BaseEntity;
import java.util.List;
import java.util.Optional;

/**
 * Generic persistence contract (UML D1). There is deliberately no delete operation: history is preserved.
 * Implementations are outside the structural phase (IC1); specific locking contracts are documented
 * on the module repositories.
 *
 * @param <T>  entity type
 * @param <ID> identifier type
 */
public interface Repository<T extends BaseEntity, ID> {

    T save(T entity);

    Optional<T> findById(ID id);

    List<T> findAll();

    boolean existsById(ID id);
}
