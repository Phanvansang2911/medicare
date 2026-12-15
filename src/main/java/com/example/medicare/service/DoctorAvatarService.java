package com.example.medicare.service;
import com.example.medicare.dto.DoctorResponse;
import com.example.medicare.entity.Doctor;
import com.example.medicare.exception.BusinessException;
import com.example.medicare.repository.DoctorRepository;
import com.example.medicare.security.CurrentUserService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Iterator;
import java.util.Locale;
import java.util.UUID;
@Service
public class DoctorAvatarService {
    private static final Logger log =
            LoggerFactory.getLogger(DoctorAvatarService.class);
    private static final long MAX_BYTES = 5L * 1024 * 1024;
    private static final long MAX_PIXELS = 16_000_000L;
    private static final int MAX_DIMENSION = 4096;
    private static final int OUTPUT_SIZE = 800;
    private static final String URL_PREFIX =
            "/api/doctors/avatars/";
    private static final String FILE_PATTERN =
            "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.jpg";
    private final DoctorRepository doctorRepo;
    private final CurrentUserService currentUserService;
    private final Path storageRoot;
    public DoctorAvatarService(
            DoctorRepository doctorRepo,
            CurrentUserService currentUserService,
            @Value("${medicare.avatar.storage-dir:${user.home}/.medicare/avatars}")
            String storageDir
    ) {
        this.doctorRepo = doctorRepo;
        this.currentUserService = currentUserService;
        this.storageRoot = Path.of(storageDir)
                .toAbsolutePath()
                .normalize();
    }
    @Transactional
    public DoctorResponse upload(MultipartFile file) {
        BufferedImage image = decodeAndResize(file);
        Doctor doctor = lockedCurrentDoctor();
        String oldUrl = doctor.getAvatarUrl();
        String fileName = UUID.randomUUID() + ".jpg";
        String newUrl = URL_PREFIX + fileName;
        Path destination = safePath(fileName);
        registerCleanup(destination, oldUrl);
        try {
            Files.createDirectories(storageRoot);
            try (var output = Files.newOutputStream(
                    destination,
                    StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE
            )) {
                if (!ImageIO.write(image, "jpeg", output)) {
                    throw new IOException("JPEG encoder unavailable");
                }
            }
        } catch (IOException ex) {
            throw new BusinessException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "Unable to store avatar"
            );
        } finally {
            image.flush();
        }
        doctor.setAvatarUrl(newUrl);
        return DoctorResponse.from(
                doctorRepo.saveAndFlush(doctor)
        );
    }
    @Transactional
    public DoctorResponse deleteAvatar() {
        Doctor doctor = lockedCurrentDoctor();
        String oldUrl = doctor.getAvatarUrl();
        doctor.setAvatarUrl(null);
        registerCleanup(null, oldUrl);
        return DoctorResponse.from(
                doctorRepo.saveAndFlush(doctor)
        );
    }
    @Transactional(readOnly = true)
    public byte[] readPublicAvatar(String fileName) {
        Path file = safePath(fileName);
        if (!doctorRepo.existsByAvatarUrlAndActiveTrue(
                URL_PREFIX + fileName
        )) {
            throw notFound();
        }
        try {
            if (!Files.isRegularFile(
                    file,
                    java.nio.file.LinkOption.NOFOLLOW_LINKS
            )) {
                throw notFound();
            }
            if (Files.size(file) > MAX_BYTES) {
                throw notFound();
            }
            return Files.readAllBytes(file);
        } catch (IOException ex) {
            throw notFound();
        }
    }
    private Doctor lockedCurrentDoctor() {
        Long userId = currentUserService
                .getCurrentUser()
                .getId();
        return doctorRepo.findByUserIdForAvatarUpdate(userId)
                .orElseThrow(() -> new BusinessException(
                        HttpStatus.FORBIDDEN,
                        "Doctor profile required"
                ));
    }
    private BufferedImage decodeAndResize(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw badRequest("Avatar file is required");
        }
        if (file.getSize() > MAX_BYTES) {
            throw new BusinessException(
                    HttpStatus.PAYLOAD_TOO_LARGE,
                    "Avatar must not exceed 5 MB"
            );
        }
        try (
                InputStream input = file.getInputStream();
                ImageInputStream imageInput =
                        ImageIO.createImageInputStream(input)
        ) {
            if (imageInput == null) {
                throw badRequest("Invalid image");
            }
            Iterator<ImageReader> readers =
                    ImageIO.getImageReaders(imageInput);
            if (!readers.hasNext()) {
                throw badRequest("Invalid image format");
            }
            ImageReader reader = readers.next();
            try {
                String format = reader.getFormatName()
                        .toLowerCase(Locale.ROOT);
                if (!format.equals("jpeg")
                        && !format.equals("jpg")
                        && !format.equals("png")) {
                    throw badRequest("Only JPEG and PNG are allowed");
                }
                reader.setInput(imageInput, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width < 1 || height < 1
                        || width > MAX_DIMENSION
                        || height > MAX_DIMENSION
                        || (long) width * height > MAX_PIXELS) {
                    throw badRequest("Image dimensions are too large");
                }
                BufferedImage source = reader.read(0);
                if (source == null) {
                    throw badRequest("Invalid image content");
                }
                try {
                    double scale = Math.min(
                            1.0,
                            (double) OUTPUT_SIZE
                                    / Math.max(width, height)
                    );
                    int targetWidth = Math.max(
                            1,
                            (int) Math.round(width * scale)
                    );
                    int targetHeight = Math.max(
                            1,
                            (int) Math.round(height * scale)
                    );
                    BufferedImage result = new BufferedImage(
                            targetWidth,
                            targetHeight,
                            BufferedImage.TYPE_INT_RGB
                    );
                    Graphics2D graphics = result.createGraphics();
                    try {
                        graphics.setColor(Color.WHITE);
                        graphics.fillRect(
                                0, 0, targetWidth, targetHeight
                        );
                        graphics.setRenderingHint(
                                RenderingHints.KEY_INTERPOLATION,
                                RenderingHints.VALUE_INTERPOLATION_BICUBIC
                        );
                        graphics.drawImage(
                                source,
                                0, 0,
                                targetWidth,
                                targetHeight,
                                null
                        );
                    } finally {
                        graphics.dispose();
                    }
                    return result;
                } finally {
                    source.flush();
                }
            } finally {
                reader.dispose();
            }
        } catch (IOException | IllegalArgumentException ex) {
            throw badRequest("Invalid or corrupted image");
        }
    }
    private Path safePath(String fileName) {
        if (fileName == null || !fileName.matches(FILE_PATTERN)) {
            throw notFound();
        }
        Path result = storageRoot
                .resolve(fileName)
                .normalize();
        if (!storageRoot.equals(result.getParent())) {
            throw notFound();
        }
        return result;
    }
    private void registerCleanup(
            Path newFile,
            String oldUrl
    ) {
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                        if (status == STATUS_COMMITTED) {
                            deleteManagedUrl(oldUrl);
                        } else if (
                                status == STATUS_ROLLED_BACK
                                && newFile != null
                        ) {
                            deleteQuietly(newFile);
                        }
                    }
                }
        );
    }
    private void deleteManagedUrl(String url) {
        if (url == null || !url.startsWith(URL_PREFIX)) {
            return;
        }
        String fileName = url.substring(URL_PREFIX.length());
        if (fileName.matches(FILE_PATTERN)) {
            deleteQuietly(safePath(fileName));
        }
    }
    private void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ex) {
            log.warn("Avatar file cleanup failed");
        }
    }
    private BusinessException badRequest(String message) {
        return new BusinessException(
                HttpStatus.BAD_REQUEST,
                message
        );
    }
    private BusinessException notFound() {
        return new BusinessException(
                HttpStatus.NOT_FOUND,
                "Avatar not found"
        );
    }
}
