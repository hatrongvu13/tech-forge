package com.htv.identity.application.usecase;

import com.htv.identity.application.dto.RoleView;
import com.htv.identity.domain.repository.RoleRepository;
import java.time.Clock;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ListRolesUseCase {

    private final RoleRepository roles;
    private final Clock clock;

    public ListRolesUseCase(RoleRepository roles, Clock clock) {
        this.roles = roles;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<RoleView> execute() {
        return roles.findAllWithPermissions(clock.instant()).stream().map(RoleView::of).toList();
    }
}
