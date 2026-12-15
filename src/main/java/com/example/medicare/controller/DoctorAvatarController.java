package com.example.medicare.controller;
import com.example.medicare.dto.DoctorResponse;
import com.example.medicare.service.DoctorAvatarService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
@RestController
@RequestMapping("/api/doctors")
@RequiredArgsConstructor
public class DoctorAvatarController {
    private final DoctorAvatarService avatarService;
    @PostMapping(
            value = "/me/avatar",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    @PreAuthorize("hasRole('DOCTOR')")
    public DoctorResponse upload(
            @RequestParam("file") MultipartFile file
    ) {
        return avatarService.upload(file);
    }
    @DeleteMapping("/me/avatar")
    @PreAuthorize("hasRole('DOCTOR')")
    public DoctorResponse deleteAvatar() {
        return avatarService.deleteAvatar();
    }
    @GetMapping(
            value = "/avatars/{fileName}",
            produces = MediaType.IMAGE_JPEG_VALUE
    )
    public ResponseEntity<byte[]> getAvatar(
            @PathVariable String fileName
    ) {
        byte[] image = avatarService.readPublicAvatar(fileName);
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_JPEG)
                .cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options", "nosniff")
                .contentLength(image.length)
                .body(image);
    }
}
