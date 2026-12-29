package com.safora.users;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {

    @Query("SELECT u FROM User u WHERE u.phone = :phone AND u.status <> com.safora.users.UserStatus.DELETED")
    Optional<User> findActiveByPhone(@Param("phone") String phone);

    @Query("SELECT u FROM User u WHERE u.email = :email AND u.status <> com.safora.users.UserStatus.DELETED")
    Optional<User> findActiveByEmail(@Param("email") String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE u.phone = :phone AND u.status <> com.safora.users.UserStatus.DELETED")
    Optional<User> findActiveByPhoneForUpdate(@Param("phone") String phone);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE u.email = :email AND u.status <> com.safora.users.UserStatus.DELETED")
    Optional<User> findActiveByEmailForUpdate(@Param("email") String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE u.id = :id")
    Optional<User> findByIdForUpdate(@Param("id") UUID id);

    @Query("SELECT COUNT(u) > 0 FROM User u WHERE u.phone = :phone AND u.status <> com.safora.users.UserStatus.DELETED")
    boolean existsActiveByPhone(@Param("phone") String phone);

    @Query("SELECT COUNT(u) > 0 FROM User u WHERE u.email = :email AND u.status <> com.safora.users.UserStatus.DELETED")
    boolean existsActiveByEmail(@Param("email") String email);

    @Query("SELECT new com.safora.users.UserAuthState(u.id, u.role, u.status, u.mustChangePassword) FROM User u WHERE u.id = :id")
    Optional<UserAuthState> findAuthStateById(@Param("id") UUID id);
}
