package com.sovereingschool.back_common.Repositories;

import org.springframework.data.jpa.repository.JpaRepository;

import com.sovereingschool.back_common.Models.Plan;

public interface PlanRepository extends JpaRepository<Plan, Long> {

}
