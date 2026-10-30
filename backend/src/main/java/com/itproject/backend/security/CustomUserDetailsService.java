package com.itproject.backend.security;

import com.itproject.backend.entity.User;
import com.itproject.backend.repository.UserRepository;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class CustomUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;

    public CustomUserDetailsService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new UsernameNotFoundException("User not found: " + username));
        return toUserDetails(user);
    }

    /** ใช้ทั้งตอน login (หาโดย username) และตอนอ่าน access token (หาโดย id ใน JwtAuthFilter) */
    public UserDetails toUserDetails(User user) {
        return org.springframework.security.core.userdetails.User
                .withUsername(user.getUsername())
                // บัญชี Google ที่ยังไม่ตั้งรหัสผ่าน: password = null แต่ Spring ไม่รับ null -> "" (BCrypt ไม่มีทาง match -> login ด้วยรหัสไม่ได้)
                .password(user.getPassword() == null ? "" : user.getPassword())
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole())))
                .build();
    }
}