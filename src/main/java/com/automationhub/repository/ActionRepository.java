package com.automationhub.repository;

import com.automationhub.entity.Action;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ActionRepository extends JpaRepository<Action, Long> {

    boolean existsByActionCode(String actionCode);

    Optional<Action> findByActionId(String actionId);

    Optional<Action> findByActionCode(String actionCode);
}
