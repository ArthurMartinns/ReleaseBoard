package dev.releaseboard;

import org.springframework.data.repository.CrudRepository;

interface Repositories extends CrudRepository<RepositoryConfig, String> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    java.util.Optional<RepositoryConfig> findLockedByName(String name);

    java.util.List<RepositoryConfig> findByNameStartingWithOrderByName(String prefix);
}
