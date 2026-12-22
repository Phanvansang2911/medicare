package com.example.medicare.security;
import com.example.medicare.entity.User;
import com.example.medicare.enums.Role;
import com.example.medicare.enums.UserStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class JwtAuthFilterTest {
    private JwtService jwtService;
    private UserDetailsServiceImpl userDetailsService;
    private JwtAuthFilter filter;
    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        jwtService = mock(JwtService.class);
        userDetailsService = mock(UserDetailsServiceImpl.class);
        filter = new JwtAuthFilter(
                jwtService,
                userDetailsService
        );
    }
    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }
    private void execute(String authorization)
            throws Exception {
        var request = new MockHttpServletRequest();
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();
        if (authorization != null) {
            request.addHeader(
                    "Authorization",
                    authorization
            );
        }
        filter.doFilter(request, response, chain);
        assertNotNull(chain.getRequest());
    }
    private void prepareUser(UserStatus status) {
        User user = User.builder()
                .email("patient@example.com")
                .passwordHash("unused")
                .fullName("Test Patient")
                .role(Role.PATIENT)
                .status(status)
                .build();
        when(jwtService.validateAndGetEmail("test-token"))
                .thenReturn(
                        Optional.of("patient@example.com")
                );
        when(userDetailsService.loadUserByUsername(
                "patient@example.com"))
                .thenReturn(new CustomUserDetails(user));
    }
    @Test
    void activeUserIsAuthenticated() throws Exception {
        prepareUser(UserStatus.ACTIVE);
        when(jwtService.extractTokenVersion("test-token"))
                .thenReturn(Optional.of(0L));
        when(userDetailsService.getTokenVersionByEmail(
                "patient@example.com"))
                .thenReturn(Optional.of(0L));
        execute("Bearer test-token");
        var auth = SecurityContextHolder
                .getContext()
                .getAuthentication();
        assertNotNull(auth);
        assertTrue(auth.isAuthenticated());
        assertEquals("patient@example.com", auth.getName());
        assertTrue(auth.getAuthorities().stream()
                .anyMatch(a ->
                        a.getAuthority().equals("ROLE_PATIENT")));
    }
    @Test
    void lockedUserIsNotAuthenticated() throws Exception {
        prepareUser(UserStatus.LOCKED);
        execute("Bearer test-token");
        assertNull(SecurityContextHolder
                .getContext()
                .getAuthentication());
    }
    @Test
    void deletedUserIsNotAuthenticated() throws Exception {
        when(jwtService.validateAndGetEmail("test-token"))
                .thenReturn(
                        Optional.of("patient@example.com")
                );
        when(userDetailsService.loadUserByUsername(
                "patient@example.com"))
                .thenThrow(
                        new UsernameNotFoundException("Deleted")
                );
        execute("Bearer test-token");
        assertNull(SecurityContextHolder
                .getContext()
                .getAuthentication());
    }
    @Test
    void invalidJwtIsNotAuthenticated() throws Exception {
        when(jwtService.validateAndGetEmail("invalid"))
                .thenReturn(Optional.empty());
        execute("Bearer invalid");
        assertNull(SecurityContextHolder
                .getContext()
                .getAuthentication());
        verifyNoInteractions(userDetailsService);
    }
    @Test
    void missingAuthorizationIsAllowedThrough()
            throws Exception {
        execute(null);
        assertNull(SecurityContextHolder
                .getContext()
                .getAuthentication());
        verifyNoInteractions(
                jwtService,
                userDetailsService
        );
    }
    @Test
    void oldTokenVersionIsRejected() throws Exception {
        prepareUser(UserStatus.ACTIVE);
        when(jwtService.extractTokenVersion("test-token"))
                .thenReturn(Optional.of(0L));
        when(userDetailsService.getTokenVersionByEmail(
                "patient@example.com"))
                .thenReturn(Optional.of(1L));
        execute("Bearer test-token");
        assertNull(SecurityContextHolder
                .getContext()
                .getAuthentication());
    }
    @Test
    void newTokenVersionIsAuthenticated() throws Exception {
        prepareUser(UserStatus.ACTIVE);
        when(jwtService.extractTokenVersion("test-token"))
                .thenReturn(Optional.of(1L));
        when(userDetailsService.getTokenVersionByEmail(
                "patient@example.com"))
                .thenReturn(Optional.of(1L));
        execute("Bearer test-token");
        var auth = SecurityContextHolder
                .getContext()
                .getAuthentication();
        assertNotNull(auth);
        assertTrue(auth.isAuthenticated());
        assertEquals("patient@example.com", auth.getName());
    }
    @Test
    void invalidTokenVersionIsRejected() throws Exception {
        prepareUser(UserStatus.ACTIVE);
        when(jwtService.extractTokenVersion("test-token"))
                .thenReturn(Optional.empty());
        when(userDetailsService.getTokenVersionByEmail(
                "patient@example.com"))
                .thenReturn(Optional.of(0L));
        execute("Bearer test-token");
        assertNull(SecurityContextHolder
                .getContext()
                .getAuthentication());
    }
    @Test
    void missingUserTokenVersionIsRejected() throws Exception {
        prepareUser(UserStatus.ACTIVE);
        when(jwtService.extractTokenVersion("test-token"))
                .thenReturn(Optional.of(0L));
        when(userDetailsService.getTokenVersionByEmail(
                "patient@example.com"))
                .thenReturn(Optional.empty());
        execute("Bearer test-token");
        assertNull(SecurityContextHolder
                .getContext()
                .getAuthentication());
    }}