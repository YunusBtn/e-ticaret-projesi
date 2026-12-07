package com.yunus.dto.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class OAuth2ExchangeRequest {

    @NotBlank(message = "Kod boş olamaz")
    @Size(max = 100, message = "Kod geçerli bir değer olmalıdır")
    private String code;



}
