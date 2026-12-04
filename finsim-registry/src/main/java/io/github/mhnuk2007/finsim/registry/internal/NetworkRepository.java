package io.github.mhnuk2007.finsim.registry.internal;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Internal: other modules must go through {@code Registry}. */
public interface NetworkRepository extends JpaRepository<NetworkEntity, String> {

  /** The unique key arbitrates creation across concurrent requests and application instances. */
  @Modifying
  @Query(
      value =
          """
      INSERT INTO registry_networks (network_id, name)
      VALUES (:id, :name)
      ON CONFLICT (network_id) DO NOTHING
      """,
      nativeQuery = true)
  int insertIfAbsent(@Param("id") String id, @Param("name") String name);
}
