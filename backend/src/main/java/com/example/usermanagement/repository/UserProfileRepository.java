package com.example.usermanagement.repository;

import com.example.usermanagement.model.UserProfile;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface UserProfileRepository extends JpaRepository<UserProfile, Long> {
    Optional<UserProfile> findByKeycloakId(String keycloakId);
    Optional<UserProfile> findByEmail(String email);
}
