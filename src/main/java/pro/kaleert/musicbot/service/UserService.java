package pro.kaleert.musicbot.service;

import com.kaleert.nyagram.api.objects.User;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pro.kaleert.musicbot.entity.UserEntity;
import pro.kaleert.musicbot.repository.UserRepository;

import java.util.Optional;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;

    public enum ServiceType { YANDEX, VK }

    public UserEntity syncUser(User telegramUser) {
        return userRepository.findById(telegramUser.getId())
                .map(u -> {
                    if (telegramUser.getUsername() != null && !telegramUser.getUsername().equals(u.getUsername())) {
                        u.setUsername(telegramUser.getUsername());
                        return userRepository.save(u);
                    }
                    return u;
                })
                .orElseGet(() -> {
                    UserEntity u = new UserEntity();
                    u.setId(telegramUser.getId());
                    u.setUsername(telegramUser.getUsername());
                    return userRepository.save(u);
                });
    }

    public UserEntity getOrCreate(Long id) {
        return userRepository.findById(id).orElseGet(() -> {
            UserEntity u = new UserEntity();
            u.setId(id);
            return userRepository.save(u);
        });
    }
    
    public Optional<UserEntity> findUser(String query) {
        try {
            long id = Long.parseLong(query);
            return userRepository.findById(id);
        } catch (NumberFormatException e) {
            String username = query.startsWith("@") ? query.substring(1) : query;
            return userRepository.findByUsernameIgnoreCase(username);
        }
    }

    public void saveToken(Long userId, ServiceType type, String token) {
        UserEntity u = getOrCreate(userId);
        // Если юзер вводит свой токен, сбрасываем "чужой" токен, чтобы он стал самостоятельным
        u.setUsingSharedTokenFrom(null);
        
        if (type == ServiceType.YANDEX) {
            u.setYandexToken(token);
        } else {
            u.setVkToken(token);
        }
        userRepository.save(u);
    }

    public String getToken(Long userId, ServiceType type) {
        UserEntity u = getOrCreate(userId);
        
        // 1. Свой токен
        String token = (type == ServiceType.YANDEX) ? u.getYandexToken() : u.getVkToken();
        if (token != null && !token.isBlank()) return token;
        
        // 2. Расшаренный токен
        if (u.getUsingSharedTokenFrom() != null) {
            Optional<UserEntity> owner = userRepository.findById(u.getUsingSharedTokenFrom());
            if (owner.isPresent() && owner.get().getAllowedSharedUsers().contains(userId)) {
                return (type == ServiceType.YANDEX) ? owner.get().getYandexToken() : owner.get().getVkToken();
            }
        }
        return null;
    }

    // Проверяет, есть ли у пользователя СВОИ токены (чтобы разрешить ему шарить их)
    public boolean hasOwnTokens(Long userId) {
        UserEntity u = getOrCreate(userId);
        boolean hasYa = u.getYandexToken() != null && !u.getYandexToken().isBlank();
        boolean hasVk = u.getVkToken() != null && !u.getVkToken().isBlank();
        return hasYa || hasVk;
    }

    @Transactional
    public void shareToken(Long ownerId, Long targetId) {
        // Проверка на цепочку (Chain sharing)
        if (!hasOwnTokens(ownerId)) {
            throw new IllegalStateException("У вас нет своих токенов для шеринга. Вы используете чужой доступ.");
        }

        UserEntity owner = getOrCreate(ownerId);
        if (!owner.getAllowedSharedUsers().contains(targetId)) {
            owner.getAllowedSharedUsers().add(targetId);
            userRepository.save(owner);
        }
        
        UserEntity target = getOrCreate(targetId);
        target.setUsingSharedTokenFrom(ownerId);
        userRepository.save(target);
    }
    
    @Transactional
    public void revokeToken(Long ownerId, Long targetId) {
        UserEntity owner = getOrCreate(ownerId);
        owner.getAllowedSharedUsers().remove(targetId);
        userRepository.save(owner);
        
        UserEntity target = getOrCreate(targetId);
        if (target.getUsingSharedTokenFrom() != null && target.getUsingSharedTokenFrom().equals(ownerId)) {
            target.setUsingSharedTokenFrom(null);
            userRepository.save(target);
        }
    }
}