package dev.releaseboard;

import org.springframework.data.repository.CrudRepository;

interface Repositories extends CrudRepository<RepositoryConfig, String> {
    java.util.List<RepositoryConfig> findByNameStartingWithOrderByName(String prefix);
}
