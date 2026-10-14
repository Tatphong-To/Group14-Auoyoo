package com.itproject.backend.repository;

import com.itproject.backend.entity.CategoryMenu;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CategoryMenuRepository extends JpaRepository<CategoryMenu, Long> {

    List<CategoryMenu> findAllByOrderBySortOrderAscIdAsc();
}
