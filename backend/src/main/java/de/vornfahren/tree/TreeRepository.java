package de.vornfahren.tree;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TreeRepository extends JpaRepository<Tree, UUID> {
}
