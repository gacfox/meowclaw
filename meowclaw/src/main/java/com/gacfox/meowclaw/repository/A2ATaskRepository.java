package com.gacfox.meowclaw.repository;

import com.gacfox.meowclaw.entity.A2ATask;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Collection;
import java.util.List;

public interface A2ATaskRepository extends JpaRepository<A2ATask, String>, JpaSpecificationExecutor<A2ATask> {
    List<A2ATask> findByStateIn(Collection<String> states);

    void deleteByContextId(String contextId);
}
