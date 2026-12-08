package com.yunus.dto.user;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class ChangePasswordRequest {

    @Size(max = 50, message = "Şifre en fazla 50 karakter olabilir.")
    private String currentPassword;

    @NotBlank(message = "Yeni şifre boş olamaz")
    @Size(min = 6, max = 50, message = "Şifre 6-50 karakter arasında olmalıdır.")   // RegisterRequest ile aynı kural
    private String newPassword;
}
