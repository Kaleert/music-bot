package pro.kaleert.musicbot.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
@Entity
@Table(name = "bot_users")
public class UserEntity {

    @Id
    private Long id;

    @Column(name = "username")
    private String username;

    @Column(name = "yandex_token", length = 512)
    private String yandexToken;

    @Column(name = "vk_token", length = 512)
    private String vkToken;

    @Column(name = "is_admin")
    private boolean isAdmin;

    @Column(name = "registered_at")
    private LocalDateTime registeredAt = LocalDateTime.now();

    @Column(name = "using_shared_token_from")
    private Long usingSharedTokenFrom;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "user_allowed_shares", joinColumns = @JoinColumn(name = "owner_id"))
    @Column(name = "allowed_user_id")
    private List<Long> allowedSharedUsers = new ArrayList<>();
}