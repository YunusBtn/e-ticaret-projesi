package com.yunus.service;

import com.yunus.dto.common.PageResponse;
import com.yunus.dto.user.ChangePasswordRequest;
import com.yunus.dto.user.UserCreateRequest;
import com.yunus.dto.user.UserResponse;
import com.yunus.dto.user.UserUpdateRequest;
import com.yunus.model.UserPrincipal;
import org.springframework.data.domain.Pageable;

public interface UserService {
    UserResponse createUser(UserCreateRequest request);

    UserResponse getUserById(Long id, UserPrincipal principal);

    UserResponse updateUser(Long id, UserUpdateRequest request);

    PageResponse<UserResponse> getAllUsers(Pageable pageable);

    void deleteUser(Long id, Long successorId);
    void  changePassword(Long userId, ChangePasswordRequest request);

}
