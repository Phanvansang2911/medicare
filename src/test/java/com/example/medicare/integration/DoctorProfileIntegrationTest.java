package com.example.medicare.integration;
import com.example.medicare.entity.*;
import com.example.medicare.enums.*;
import com.example.medicare.repository.*;
import com.example.medicare.security.JwtService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterAll;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Year;
import java.util.Comparator;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:mysql://localhost:3306/medicare_test?useSSL=false&serverTimezone=Asia/Ho_Chi_Minh&allowPublicKeyRetrieval=true",
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "medicare.jwt.secret=medicare-doctor-profile-test-secret-DO-NOT-DEPLOY",
    "spring.servlet.multipart.max-file-size=5MB",
    "spring.servlet.multipart.max-request-size=6MB"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class DoctorProfileIntegrationTest {
    private static final Path AVATAR_ROOT = Path.of(
            System.getProperty("java.io.tmpdir"),
            "medicare-avatar-qa-" + UUID.randomUUID()
    ).toAbsolutePath().normalize();
    @DynamicPropertySource
    static void avatarStorage(DynamicPropertyRegistry registry) {
        registry.add(
                "medicare.avatar.storage-dir",
                AVATAR_ROOT::toString
        );
    }
    @Autowired
    private MockMvc mvc;
    @Autowired
    private JwtService jwt;
    @Autowired
    private UserRepository users;
    @Autowired
    private DoctorRepository doctors;
    @Autowired
    private SpecialtyRepository specialties;
    private User user(Role role) {
        return users.saveAndFlush(
                User.builder()
                        .email("profile-" + UUID.randomUUID()
                                + "@example.invalid")
                        .fullName("Profile QA " + role)
                        .passwordHash("unused")
                        .phone("0900000000")
                        .role(role)
                        .status(UserStatus.ACTIVE)
                        .build()
        );
    }
    private Doctor doctor(boolean active) {
        Specialty specialty = specialties.saveAndFlush(
                Specialty.builder()
                        .name("ProfileQA-" + UUID.randomUUID())
                        .active(true)
                        .build()
        );
        return doctors.saveAndFlush(
                Doctor.builder()
                        .user(user(Role.DOCTOR))
                        .specialty(specialty)
                        .degree("QA degree")
                        .description("Synthetic QA profile")
                        .active(active)
                        .build()
        );
    }
    private String auth(User user) {
        return "Bearer " + jwt.generateToken(user);
    }
    private String profileJson(int year) {
        return """
                {
                    "fullName": "Updated QA Doctor",
                    "phone": "0900000001",
                    "degree": "QA qualification",
                    "description": "QA description",
                    "practiceStartYear": %d,
                    "education": "QA education",
                    "workExperience": "QA experience",
                    "expertise": "QA expertise"
                }
                """.formatted(year);
    }
    private MockMultipartFile imageFile() throws Exception {
        BufferedImage image = new BufferedImage(
                64, 64, BufferedImage.TYPE_INT_RGB
        );
        ByteArrayOutputStream output =
                new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        image.flush();
        return new MockMultipartFile(
                "file",
                "qa-avatar.png",
                "image/png",
                output.toByteArray()
        );
    }
    private String uploadAvatar(Doctor doctor) throws Exception {
        mvc.perform(
                multipart("/api/doctors/me/avatar")
                        .file(imageFile())
                        .header(
                                "Authorization",
                                auth(doctor.getUser())
                        )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.avatarUrl").isNotEmpty());
        return doctors.findById(doctor.getId())
                .orElseThrow()
                .getAvatarUrl();
    }
    private Path avatarFile(String url) {
        return AVATAR_ROOT.resolve(
                url.substring(url.lastIndexOf('/') + 1)
        );
    }
    @Test
    void dp01_guestCanListDoctors() throws Exception {
        Doctor doctor = doctor(true);
        mvc.perform(
                get("/api/doctors")
                        .param(
                                "specialtyId",
                                doctor.getSpecialty()
                                        .getId().toString()
                        )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id")
                        .value(doctor.getId().intValue()));
    }
    @Test
    void dp02_publicListDoesNotExposePrivateFields()
            throws Exception {
        Doctor doctor = doctor(true);
        mvc.perform(
                get("/api/doctors")
                        .param(
                                "specialtyId",
                                doctor.getSpecialty()
                                        .getId().toString()
                        )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].email")
                        .doesNotHaveJsonPath())
                .andExpect(jsonPath("$[0].phone")
                        .doesNotHaveJsonPath())
                .andExpect(jsonPath("$[0].userId")
                        .doesNotHaveJsonPath());
    }
    @Test
    void dp03_guestCanReadActiveDoctorDetail()
            throws Exception {
        Doctor doctor = doctor(true);
        mvc.perform(
                get("/api/doctors/{id}", doctor.getId())
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id")
                        .value(doctor.getId().intValue()))
                .andExpect(jsonPath("$.email")
                        .doesNotHaveJsonPath())
                .andExpect(jsonPath("$.phone")
                        .doesNotHaveJsonPath())
                .andExpect(jsonPath("$.userId")
                        .doesNotHaveJsonPath());
    }
    @Test
    void dp04_inactiveDoctorIsNotPublic()
            throws Exception {
        Doctor doctor = doctor(false);
        mvc.perform(
                get("/api/doctors/{id}", doctor.getId())
        )
                .andExpect(status().isNotFound());
        mvc.perform(
                get("/api/doctors")
                        .param(
                                "specialtyId",
                                doctor.getSpecialty()
                                        .getId().toString()
                        )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }
    @Test
    void dp05_doctorCanReadOwnPrivateProfile()
            throws Exception {
        Doctor doctor = doctor(true);
        mvc.perform(
                get("/api/doctors/me")
                        .header(
                                "Authorization",
                                auth(doctor.getUser())
                        )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email")
                        .value(doctor.getUser().getEmail()))
                .andExpect(jsonPath("$.userId")
                        .value(doctor.getUser().getId().intValue()));
    }
    @Test
    void dp06_doctorCanUpdateOwnProfile()
            throws Exception {
        Doctor doctor = doctor(true);
        mvc.perform(
                put("/api/doctors/me")
                        .header(
                                "Authorization",
                                auth(doctor.getUser())
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(profileJson(2015))
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName")
                        .value("Updated QA Doctor"))
                .andExpect(jsonPath("$.practiceStartYear")
                        .value(2015))
                .andExpect(jsonPath("$.education")
                        .value("QA education"))
                .andExpect(jsonPath("$.workExperience")
                        .value("QA experience"))
                .andExpect(jsonPath("$.expertise")
                        .value("QA expertise"));
    }
    @Test
    void dp07_profilePersistsAndDoesNotModifyAnotherDoctor()
            throws Exception {
        Doctor owner = doctor(true);
        Doctor other = doctor(true);
        mvc.perform(
                put("/api/doctors/me")
                        .header(
                                "Authorization",
                                auth(owner.getUser())
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(profileJson(2015))
        )
                .andExpect(status().isOk());
        Doctor saved = doctors.findById(owner.getId())
                .orElseThrow();
        assertEquals(
                Integer.valueOf(2015),
                saved.getPracticeStartYear()
        );
        assertEquals("QA education", saved.getEducation());
        assertEquals("QA experience", saved.getWorkExperience());
        assertEquals("QA expertise", saved.getExpertise());
        Doctor untouched = doctors.findById(other.getId())
                .orElseThrow();
        assertNull(untouched.getPracticeStartYear());
        assertNull(untouched.getEducation());
        mvc.perform(
                get("/api/doctors/{id}", owner.getId())
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.practiceStartYear")
                        .value(2015))
                .andExpect(jsonPath("$.expertise")
                        .value("QA expertise"));
    }
    @Test
    void dp08_rejectFuturePracticeYear()
            throws Exception {
        Doctor doctor = doctor(true);
        mvc.perform(
                put("/api/doctors/me")
                        .header(
                                "Authorization",
                                auth(doctor.getUser())
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                                profileJson(
                                        Year.now().getValue() + 1
                                )
                        )
        )
                .andExpect(status().isBadRequest());
    }
    @Test
    void dp09_rejectPracticeYearBefore1900()
            throws Exception {
        Doctor doctor = doctor(true);
        mvc.perform(
                put("/api/doctors/me")
                        .header(
                                "Authorization",
                                auth(doctor.getUser())
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(profileJson(1899))
        )
                .andExpect(status().isBadRequest());
    }
    @Test
    void dp10_rejectBlankFullName() throws Exception {
        Doctor doctor = doctor(true);
        mvc.perform(
                put("/api/doctors/me")
                        .header(
                                "Authorization",
                                auth(doctor.getUser())
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                                profileJson(2015).replace(
                                        "Updated QA Doctor",
                                        "   "
                                )
                        )
        )
                .andExpect(status().isBadRequest());
    }
    @Test
    void dp11_rejectOversizedEducation() throws Exception {
        Doctor doctor = doctor(true);
        mvc.perform(
                put("/api/doctors/me")
                        .header(
                                "Authorization",
                                auth(doctor.getUser())
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                                profileJson(2015).replace(
                                        "QA education",
                                        "x".repeat(4001)
                                )
                        )
        )
                .andExpect(status().isBadRequest());
    }
    @Test
    void dp12_patientCannotUpdateDoctorProfile()
            throws Exception {
        mvc.perform(
                put("/api/doctors/me")
                        .header(
                                "Authorization",
                                auth(user(Role.PATIENT))
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(profileJson(2015))
        )
                .andExpect(status().isForbidden());
    }
    @Test
    void dp13_anonymousCannotUpdateDoctorProfile()
            throws Exception {
        mvc.perform(
                put("/api/doctors/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(profileJson(2015))
        )
                .andExpect(status().is4xxClientError());
    }
    @Test
    void dp14_adminCanListAndReactivateInactiveDoctor()
            throws Exception {
        Doctor doctor = doctor(false);
        String adminAuth = auth(user(Role.ADMIN));
        mvc.perform(
                get("/api/admin/doctors")
                        .header("Authorization", adminAuth)
                        .param(
                                "specialtyId",
                                doctor.getSpecialty()
                                        .getId().toString()
                        )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].active")
                        .value(false))
                .andExpect(jsonPath("$[0].email")
                        .value(doctor.getUser().getEmail()));
        mvc.perform(
                patch(
                        "/api/admin/doctors/{id}/toggle",
                        doctor.getId()
                )
                        .header("Authorization", adminAuth)
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));
        mvc.perform(
                get("/api/doctors/{id}", doctor.getId())
        )
                .andExpect(status().isOk());
    }
    @Test
    void dp15_patientCannotAccessAdminDirectory()
            throws Exception {
        mvc.perform(
                get("/api/admin/doctors")
                        .header(
                                "Authorization",
                                auth(user(Role.PATIENT))
                        )
        )
                .andExpect(status().isForbidden());
    }
    @Test
    void dp16_uploadValidPngAndServeJpeg()
            throws Exception {
        Doctor doctor = doctor(true);
        String url = uploadAvatar(doctor);
        assertNotNull(url);
        assertTrue(Files.isRegularFile(avatarFile(url)));
        BufferedImage image = ImageIO.read(
                avatarFile(url).toFile()
        );
        assertNotNull(image);
        assertTrue(image.getWidth() <= 800);
        assertTrue(image.getHeight() <= 800);
        image.flush();
        mvc.perform(get(url))
                .andExpect(status().isOk())
                .andExpect(content()
                        .contentType(MediaType.IMAGE_JPEG))
                .andExpect(header().string(
                        "X-Content-Type-Options",
                        "nosniff"
                ));
        mvc.perform(
                get("/api/doctors/{id}", doctor.getId())
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.avatarUrl").value(url));
    }
    @Test
    void dp17_rejectFakeImage() throws Exception {
        Doctor doctor = doctor(true);
        MockMultipartFile fake = new MockMultipartFile(
                "file",
                "fake.png",
                "image/png",
                "not a real image".getBytes(
                        java.nio.charset.StandardCharsets.UTF_8
                )
        );
        mvc.perform(
                multipart("/api/doctors/me/avatar")
                        .file(fake)
                        .header(
                                "Authorization",
                                auth(doctor.getUser())
                        )
        )
                .andExpect(status().isBadRequest());
        assertNull(
                doctors.findById(doctor.getId())
                        .orElseThrow()
                        .getAvatarUrl()
        );
    }
    @Test
    void dp18_patientCannotUploadDoctorAvatar()
            throws Exception {
        mvc.perform(
                multipart("/api/doctors/me/avatar")
                        .file(imageFile())
                        .header(
                                "Authorization",
                                auth(user(Role.PATIENT))
                        )
        )
                .andExpect(status().isForbidden());
    }
    @Test
    void dp19_replaceAvatarRemovesPreviousFile()
            throws Exception {
        Doctor doctor = doctor(true);
        String first = uploadAvatar(doctor);
        String second = uploadAvatar(doctor);
        assertNotEquals(first, second);
        assertFalse(Files.exists(avatarFile(first)));
        assertTrue(Files.exists(avatarFile(second)));
        mvc.perform(get(first))
                .andExpect(status().isNotFound());
        mvc.perform(get(second))
                .andExpect(status().isOk());
    }
    @Test
    void dp20_deleteAvatarRemovesFileAndDatabaseReference()
            throws Exception {
        Doctor doctor = doctor(true);
        String url = uploadAvatar(doctor);
        mvc.perform(
                delete("/api/doctors/me/avatar")
                        .header(
                                "Authorization",
                                auth(doctor.getUser())
                        )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.avatarUrl").isEmpty());
        assertNull(
                doctors.findById(doctor.getId())
                        .orElseThrow()
                        .getAvatarUrl()
        );
        assertFalse(Files.exists(avatarFile(url)));
        mvc.perform(get(url))
                .andExpect(status().isNotFound());
    }
    @Test
    void dp21_rejectOversizedAvatar() throws Exception {
        Doctor doctor = doctor(true);
        MockMultipartFile oversized = new MockMultipartFile(
                "file",
                "oversized.png",
                "image/png",
                new byte[5 * 1024 * 1024 + 1]
        );
        mvc.perform(
                multipart("/api/doctors/me/avatar")
                        .file(oversized)
                        .header(
                                "Authorization",
                                auth(doctor.getUser())
                        )
        )
                .andExpect(status().isPayloadTooLarge());
        assertNull(
                doctors.findById(doctor.getId())
                        .orElseThrow()
                        .getAvatarUrl()
        );
    }
    @Test
    void dp22_rejectOversizedImageDimensions()
            throws Exception {
        Doctor doctor = doctor(true);
        BufferedImage image = new BufferedImage(
                4097, 32, BufferedImage.TYPE_INT_RGB
        );
        ByteArrayOutputStream output =
                new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        image.flush();
        MockMultipartFile oversized = new MockMultipartFile(
                "file",
                "wide-image.png",
                "image/png",
                output.toByteArray()
        );
        mvc.perform(
                multipart("/api/doctors/me/avatar")
                        .file(oversized)
                        .header(
                                "Authorization",
                                auth(doctor.getUser())
                        )
        )
                .andExpect(status().isBadRequest());
        assertNull(
                doctors.findById(doctor.getId())
                        .orElseThrow()
                        .getAvatarUrl()
        );
    }
    @Test
    void dp23_rejectSvgAvatar() throws Exception {
        Doctor doctor = doctor(true);
        MockMultipartFile svg = new MockMultipartFile(
                "file",
                "avatar.svg",
                "image/svg+xml",
                """
                <svg xmlns="http://www.w3.org/2000/svg"
                     width="32" height="32">
                    <rect width="32" height="32"/>
                </svg>
                """.getBytes(
                        java.nio.charset.StandardCharsets.UTF_8
                )
        );
        mvc.perform(
                multipart("/api/doctors/me/avatar")
                        .file(svg)
                        .header(
                                "Authorization",
                                auth(doctor.getUser())
                        )
        )
                .andExpect(status().isBadRequest());
        assertNull(
                doctors.findById(doctor.getId())
                        .orElseThrow()
                        .getAvatarUrl()
        );
    }
    @Test
    void dp24_inactiveDoctorAvatarIsNotPublic()
            throws Exception {
        Doctor doctor = doctor(true);
        String url = uploadAvatar(doctor);
        mvc.perform(get(url))
                .andExpect(status().isOk());
        mvc.perform(
                patch(
                        "/api/admin/doctors/{id}/toggle",
                        doctor.getId()
                )
                        .header(
                                "Authorization",
                                auth(user(Role.ADMIN))
                        )
        )
                .andExpect(status().isOk());
        mvc.perform(get(url))
                .andExpect(status().isNotFound());
        assertTrue(Files.exists(avatarFile(url)));
    }
    @Test
    void dp25_patientCannotDeleteDoctorAvatar()
            throws Exception {
        Doctor doctor = doctor(true);
        String url = uploadAvatar(doctor);
        mvc.perform(
                delete("/api/doctors/me/avatar")
                        .header(
                                "Authorization",
                                auth(user(Role.PATIENT))
                        )
        )
                .andExpect(status().isForbidden());
        assertEquals(
                url,
                doctors.findById(doctor.getId())
                        .orElseThrow()
                        .getAvatarUrl()
        );
        assertTrue(Files.exists(avatarFile(url)));
    }
    @Test
    void dp26_invalidAvatarFileNameIsRejected()
            throws Exception {
        mvc.perform(
                get("/api/doctors/avatars/invalid-file.jpg")
        )
                .andExpect(status().isNotFound());
        mvc.perform(
                get("/api/doctors/avatars/example.svg")
        )
                .andExpect(status().isNotFound());
        mvc.perform(
                get("/api/doctors/avatars/unknown.png")
        )
                .andExpect(status().isNotFound());
    }
    @AfterAll
    static void cleanupAvatarFiles() throws Exception {
        if (!Files.exists(AVATAR_ROOT)) {
            return;
        }
        try (var paths = Files.walk(AVATAR_ROOT)) {
            for (Path path : paths
                    .sorted(Comparator.reverseOrder())
                    .toList()) {
                Files.deleteIfExists(path);
            }
        }
    }
}
