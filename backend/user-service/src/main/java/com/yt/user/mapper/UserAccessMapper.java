package com.yt.user.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Mapper
public interface UserAccessMapper {
    Optional<UserAccount> findAccountByUsername(@Param("username") String username);

    Optional<UserAccess> findUserAccessBySubject(@Param("userId") long userId);

    Optional<UserAccess> findUserAccessByToken(@Param("userId") long userId, @Param("tokenId") byte[] tokenId);

    int recordLogin(@Param("userId") long userId, @Param("outcome") String outcome);

    int insertRevokedToken(@Param("userId") long userId, @Param("tokenId") byte[] tokenId,
                           @Param("expiresAtUtc") LocalDateTime expiresAtUtc);

    final class UserAccount {
        private long id;
        private String username;
        private String passwordHash;
        private String status;

        public long getId() { return id; }

        public String getUsername() { return username; }

        public String getPasswordHash() { return passwordHash; }

        public String getStatus() { return status; }
    }

    final class UserAccess {
        private long userId;
        private String status;
        private List<String> roles = new ArrayList<>();
        private List<AuthorizationScope> scopes = new ArrayList<>();
        private boolean tokenRevoked;

        public long getUserId() { return userId; }

        public String getStatus() { return status; }

        public List<String> getRoles() { return roles; }

        public List<AuthorizationScope> getScopes() { return scopes; }

        public boolean isTokenRevoked() { return tokenRevoked; }
    }

    final class AuthorizationScope {
        private long id;
        private String label;

        public long getId() { return id; }

        public String getLabel() { return label; }
    }
}
