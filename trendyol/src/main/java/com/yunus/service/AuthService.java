package com.yunus.service;

import com.yunus.dto.auth.AuthResponse;
import com.yunus.dto.auth.LoginRequest;
import com.yunus.dto.auth.OAuth2ExchangeRequest;
import com.yunus.dto.auth.RefreshRequest;
import com.yunus.dto.auth.RegisterRequest;


public interface AuthService {

    AuthResponse register(RegisterRequest request);

    AuthResponse login(LoginRequest request);

    AuthResponse refresh(RefreshRequest request);

    void logout(RefreshRequest request);

    AuthResponse exchangeOAuth2Code(OAuth2ExchangeRequest request);
}