package com.yunus.service;


import com.yunus.dto.common.PageResponse;
import com.yunus.dto.user.ChangePasswordRequest;
import com.yunus.dto.user.UserCreateRequest;
import com.yunus.dto.user.UserResponse;
import com.yunus.dto.user.UserUpdateRequest;
import com.yunus.entity.User;
import com.yunus.enums.OrderStatus;
import com.yunus.enums.Role;
import com.yunus.exception.BusinessException;
import com.yunus.exception.ErrorType;
import com.yunus.mapper.UserMapper;
import com.yunus.model.UserPrincipal;
import com.yunus.repository.NotificationRepository;
import com.yunus.repository.OrderRepository;
import com.yunus.repository.UserIdentityRepository;
import com.yunus.repository.UserRepository;
import com.yunus.util.EmailNormalizer;
import com.yunus.util.PageableValidator;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Set;
import java.util.UUID;

/**
 * NE İŞE YARAR? Kullanıcı hesabıyla ilgili bütün iş kuralları burada: ekleme, listeleme, güncelleme, silme, şifre değiştirme.
 * <p>
 * HANGİ SORUN? Kurallar (son yönetici silinemez, şifre onaysız değişemez...) controller'lara dağılmasın, tek yerde dursun.
 * Kural bozulursa BusinessException fırlatılır; GlobalExceptionHandler onu doğru HTTP koduna çevirir.
 * <p>
 * BAĞLANTILARI: UserController -> bu sınıf -> UserRepository. Hesap silinince ya da şifre değişince
 * RefreshTokenService açık oturumları kapatır.
 */
@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {

    // Listeleme sadece bu alanlara göre sıralanabilir. Sınır olmasa password gibi bir alana göre de sıralatılabilirdi
    private static final Set<String> USER_SORT_FIELDS = Set.of("id", "username", "email", "role");

    // Henüz tamamlanmamış siparişler: bunlardan biri varken hesap silinemez
    private static final Set<OrderStatus> ACTIVE_ORDER_STATUSES =
            Set.of(OrderStatus.PENDING, OrderStatus.PAID, OrderStatus.SHIPPED);

    private final UserRepository userRepository;
    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;   // BCrypt: şifrenin kendisini değil, geri döndürülemeyen özetini saklarız
    private final NotificationRepository notificationRepository;
    private final OrderRepository orderRepository;
    private final RefreshTokenService refreshTokenService;         // oturumları kapatmak için
    private final UserIdentityRepository userIdentityRepository;   // hesabın Google bağlantısı

    @Override
    public UserResponse createUser(UserCreateRequest request) {
        // Ali@x.com ile ali@x.com aynı kişi sayılsın diye adresi tek biçime getiriyoruz
        String email = EmailNormalizer.normalize(request.getEmail());

        if (userRepository.existsByEmail(email)) {
            throw new BusinessException(ErrorType.DUPLICATE_ENTRY, "e-posta adresi");
        }
        User user = userMapper.toEntity(request);
        user.setEmail(email);
        user.setRole(request.getRole() != null ? request.getRole() : Role.USER);

        user.setPassword(passwordEncoder.encode(request.getPassword()));

        User savedUser = userRepository.save(user);

        return userMapper.toResponse(savedUser);
    }

    @Override
    @Transactional(readOnly = true)
    public UserResponse getUserById(Long id, UserPrincipal principal) {

        // Başkasının kaydını isteyene "yetkin yok" değil "bulunamadı" diyoruz: o numarada biri olduğunu öğrenmesin
        if (!principal.isAdmin() && !principal.getId().equals(id)) {
            throw userNotFound(id);
        }

        return userMapper.toResponse(findActiveUserOrThrow(id));
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<UserResponse> getAllUsers(Pageable pageable) {

        PageableValidator.validateSort(pageable, USER_SORT_FIELDS);

        Page<UserResponse> page = userRepository.findAllByDeletedAtIsNull(pageable)
                .map(userMapper::toResponse);

        return PageResponse.from(page);

    }

    @Override
    @Transactional
    public UserResponse updateUser(Long id, UserUpdateRequest request) {
        User existingUser = findActiveUserOrThrow(id);
        String email = EmailNormalizer.normalize(request.getEmail());


        // IdNot: kendi adını değiştirmeden kaydeden kullanıcı "bu ad alınmış" hatası almasın
        if (userRepository.existsByUsernameAndIdNot(request.getUsername(), id)) {
            throw new BusinessException(ErrorType.DUPLICATE_ENTRY, "Kullanıcı adı");
        }

        if (userRepository.existsByEmailAndIdNot(email, id)) {
            throw new BusinessException(ErrorType.DUPLICATE_ENTRY, "e-posta adresi");
        }

        // Son yöneticinin yetkisi düşerse sistemi yönetecek kimse kalmaz
        boolean demoting = request.getRole() != null && request.getRole() != Role.ADMIN;

        if (demoting && isLastAdmin(existingUser)) {
            throw new BusinessException(ErrorType.LAST_ADMIN_PROTECTED);
        }

        existingUser.setUsername(request.getUsername());
        existingUser.setEmail(email);

        if (request.getRole() != null) {
            existingUser.setRole(request.getRole());
        }

        return userMapper.toResponse(saveOrThrowDuplicate(existingUser));
    }

    /**
     * Satırı silmez, kişisel bilgileri siler (anonimleştirir). Çünkü geçmiş siparişler bu kullanıcıya bağlı:
     * satır silinseydi sipariş kayıtları sahipsiz kalırdı.
     *
     * @param successorId silinen kişi son yöneticiyse yetkiyi devralacak kullanıcı, değilse boş bırakılabilir
     */
    @Override
    @Transactional
    public void deleteUser(Long id, Long successorId) {

        User target = findActiveUserOrThrow(id);

        if (orderRepository.existsByUserIdAndStatusIn(id, ACTIVE_ORDER_STATUSES)) {
            throw new BusinessException(ErrorType.USER_HAS_ACTIVE_ORDERS);
        }

        if (isLastAdmin(target)) {
            if (successorId == null) {
                throw new BusinessException(ErrorType.LAST_ADMIN_PROTECTED,
                        "Devralacak kullanıcıyı successorId ile belirtin");
            }

            if (successorId.equals(id)) {
                throw new BusinessException(ErrorType.VALIDATION_ERROR, "Devralan kişi silinen kişi olamaz");
            }

            User successor = findActiveUserOrThrow(successorId);
            successor.setRole(Role.ADMIN);

        }

        // Rastgele ek: kullanıcı adı ve e-posta tabloda tekil olmalı, iki silinmiş hesap çakışmasın
        String token = UUID.randomUUID().toString();

        target.setUsername("deleted-" + token);
        target.setEmail("deleted-" + token + "@deleted.invalid");
        target.setPassword(passwordEncoder.encode(UUID.randomUUID().toString()));   // kimsenin bilmediği bir şifre
        target.setRole(Role.USER);
        target.setDeletedAt(LocalDateTime.now());

        // save() yok: kayıt bu transaction'da okunduğu için Hibernate değişikliği commit'te kendisi yazar (dirty checking)

        notificationRepository.deleteByUserId(id);
        userIdentityRepository.deleteByUserId(id);
        refreshTokenService.revokeAllForUser(id);

    }

    /**
     * Giriş yapmış kullanıcının kendi şifresini değiştirmesi.
     * <p>
     * Giriş yapmış olmak neden yetmiyor? Açık bırakılan bir bilgisayarı ya da çalınan bir token'ı kullanan kişi de
     * "giriş yapmış" görünür. Mevcut şifreyi sorarak karşımızdakinin gerçekten hesap sahibi olduğunu anlıyoruz.
     */
    @Override
    @Transactional   // yeni şifre ile oturumların kapanması birlikte olur: ya ikisi de ya hiçbiri
    public void changePassword(Long userId, ChangePasswordRequest request) {
        User user = findActiveUserOrThrow(userId);
        String currentHash = user.getPassword();   // Google ile açılan hesapta null: o kullanıcının şifresi hiç olmadı

        // 1) Şifresi yoksa soracağımız bir "mevcut şifre" de yok, yani kim olduğunu doğrulayamayız: reddet.
        //    Eskiden burada hiçbir şey sormadan yeni şifre yazılıyordu. Oturumu ele geçiren biri kendi şifresini
        //    belirleyip, 15 dakikalık bir token'ı hesaba kalıcı girişe çevirebilirdi
        if (currentHash == null) {
            throw new BusinessException(ErrorType.PASSWORD_NOT_SET);
        }

        // 2) Mevcut şifre doğru mu? equals ile karşılaştıramayız: tabloda şifre değil özeti var, matches() özeti karşılaştırır
        String current = request.getCurrentPassword();
        if (current == null || !passwordEncoder.matches(current, currentHash)) {
            throw new BusinessException(ErrorType.CURRENT_PASSWORD_INVALID);
        }

        // 3) Yeni şifrenin özetini yaz (save() gerekmez, commit'te kendisi kaydedilir)
        user.setPassword(passwordEncoder.encode(request.getNewPassword()));

        // 4) Bütün oturumları kapat: hesap başkasının elindeyse o da dışarıda kalsın.
        //    Elindeki access token en fazla 15 dakika daha çalışır, sonra yenileyemez
        refreshTokenService.revokeAllForUser(userId);
    }

    // ForUpdate: yönetici satırlarını kilitler. Kilit olmasa iki yönetici aynı anda silinip geriye hiç yönetici kalmayabilirdi
    private boolean isLastAdmin(User user) {
        if (user.getRole() != Role.ADMIN) {
            return false;
        }
        return userRepository.findAllByRoleForUpdate(Role.ADMIN).size() <= 1;
    }

    private BusinessException userNotFound(Long id) {
        return new BusinessException(ErrorType.NOT_FOUND, "Kullanıcı bulunamadı, id: " + id);
    }

    // Silinmiş hesap yok sayılır
    private User findActiveUserOrThrow(Long id) {
        return userRepository.findByIdAndDeletedAtIsNull(id)
                .orElseThrow(() -> userNotFound(id));
    }


    // Yukarıdaki "bu ad alınmış mı?" kontrolünden hemen sonra başkası aynı adı alabilir; son sözü veritabanı söyler.
    // saveAndFlush: UPDATE commit'i beklemeden hemen gider, böylece hatayı burada yakalayabiliriz
    private User saveOrThrowDuplicate(User user) {
        try {
            return userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            throw new BusinessException(ErrorType.DUPLICATE_ENTRY, "Bu kullanıcı adı veya e-posta adresi zaten kullanılıyor");
        }

    }
}