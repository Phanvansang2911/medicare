package com.example.medicare.config;
import com.example.medicare.entity.DepositPolicySnapshot;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.validation.annotation.Validated;
@Getter
@Setter
@Validated
@Configuration
@ConfigurationProperties(prefix = "medicare.deposit")
public class DepositProperties {
    private boolean enabled = false;
    @Min(1000)
    @Max(100000000)
    private long amount = 50000;
    @Min(1)
    @Max(60)
    private int holdMinutes = 15;

    @Min(1)
    private int confirmationCutoffMinutes = 120;

    @Min(1)
    private int minimumDoctorMinutes = 15;

    public DepositPolicySnapshot snapshot(BookingProperties booking) {
        return new DepositPolicySnapshot(1, holdMinutes, confirmationCutoffMinutes, minimumDoctorMinutes,
                booking.getConfirmTimeoutHours(), booking.getCancelMinHours(), booking.getMinAdvanceHours(),
                100, 0);
    }
}
