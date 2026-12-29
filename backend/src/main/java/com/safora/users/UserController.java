package com.safora.users;

import com.safora.auth.AuthCookies;
import com.safora.config.AuthUserPrincipal;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users")
public class UserController {

    private final UserService userService;
    private final AuthCookies authCookies;

    public UserController(UserService userService, AuthCookies authCookies) {
        this.userService = userService;
        this.authCookies = authCookies;
    }

    @GetMapping("/me")
    public ResponseEntity<UserProfileResponse> me(@AuthenticationPrincipal AuthUserPrincipal principal) {
        return ResponseEntity.ok(userService.getProfile(principal.userId()));
    }

    @DeleteMapping("/me")
    public ResponseEntity<Void> deleteMe(@AuthenticationPrincipal AuthUserPrincipal principal,
                                         HttpServletResponse response) {
        userService.deleteAndAnonymize(principal.userId());
        authCookies.clearAuthCookies(response);
        return ResponseEntity.noContent().build();
    }
}
