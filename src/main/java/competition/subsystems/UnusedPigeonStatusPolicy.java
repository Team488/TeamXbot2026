package competition.subsystems;

import com.ctre.phoenix6.hardware.Pigeon2;
import competition.electrical_contract.Contract2026;
import competition.electrical_contract.ElectricalContract;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import xbot.common.controls.sensors.XGyro;

import javax.inject.Inject;
import javax.inject.Singleton;

@Singleton
public final class UnusedPigeonStatusPolicy {
    private static final Logger log = LogManager.getLogger(UnusedPigeonStatusPolicy.class);
    private final Pigeon2 unusedPigeon;

    @Inject
    public UnusedPigeonStatusPolicy(ElectricalContract contract) {
        if (contract.getClass() != Contract2026.class || contract.getIMUInfo().imuType() != XGyro.ImuType.navX) {
            unusedPigeon = null;
            return;
        }
        var info = ((Contract2026) contract).pigeon2();
        var candidate = new Pigeon2(info.channel, info.canBusId.toPhoenixCANBus());
        var version = candidate.getVersion(false).waitForUpdate(1, false);
        if (!version.getStatus().isOK()) {
            log.warn("Unused Pigeon {} on {} not observed during bounded probe: {}. No rates changed.",
                    info.channel, info.canBusId.id(), version.getStatus());
            candidate.close();
            unusedPigeon = null;
            return;
        }
        unusedPigeon = candidate;
        configure(unusedPigeon, info.canBusId.id());
    }

    static void configure(Pigeon2 pigeon, String bus) {
        String device = "Unused Pigeon " + pigeon.getDeviceID() + " on " + bus;
        var version = pigeon.getVersion(false);
        MotorStatusPolicy.applyUntilAcknowledged(device + " version frequency",
                () -> version.setUpdateFrequency(10, 0.25));
        MotorStatusPolicy.applyUntilAcknowledged(device + " unused status optimization",
                () -> pigeon.optimizeBusUtilization(4, 0.25));
        double versionHz = version.getAppliedUpdateFrequency();
        double yawHz = pigeon.getYaw(false).getAppliedUpdateFrequency();
        if (!Double.isFinite(versionHz) || versionHz < 10 || !Double.isFinite(yawHz) || yawHz < 4) {
            throw new IllegalStateException(device + " invalid applied status rates: version=" + versionHz + ", yaw=" + yawHz);
        }
        String prefix = "CANStatus/" + bus + "/" + pigeon.getDeviceID() + "/";
        org.littletonrobotics.junction.Logger.recordOutput(prefix + "VersionHz", versionHz);
        org.littletonrobotics.junction.Logger.recordOutput(prefix + "UnusedPigeonYawHz", yawHz);
        log.info("{} status optimization acknowledged; version={} Hz, unused yaw={} Hz. NavX unchanged.",
                device, versionHz, yawHz);
    }
}
