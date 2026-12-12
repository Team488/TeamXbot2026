package competition.subsystems;

import com.ctre.phoenix6.BaseStatusSignal;
import com.ctre.phoenix6.StatusCode;
import com.ctre.phoenix6.StatusSignal;
import com.ctre.phoenix6.hardware.TalonFX;
import com.ctre.phoenix6.jni.ErrorReportingJNI;
import org.apache.logging.log4j.LogManager;
import org.littletonrobotics.junction.Logger;
import xbot.common.controls.actuators.XCANMotorController;
import xbot.common.controls.actuators.wpi_adapters.CANTalonFxWpiAdapter;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Supplier;

public final class MotorStatusPolicy {
    public enum Usage {
        CONTROL_FEEDBACK(50, 4),
        TELEMETRY(4, 4),
        CURRENT_FEEDBACK(4, 50);

        private final double rotorHz;
        private final double currentHz;

        Usage(double rotorHz, double currentHz) {
            this.rotorHz = rotorHz;
            this.currentHz = currentHz;
        }
    }

    private record SignalPolicy(String location, double frequencyHz, boolean intentionallySlow) { }

    private static final org.apache.logging.log4j.Logger log = LogManager.getLogger(MotorStatusPolicy.class);
    private static final Map<BaseStatusSignal, SignalPolicy> signals = Collections.synchronizedMap(new IdentityHashMap<>());
    private static final double CONFIG_TIMEOUT_SECONDS = 0.25;

    private MotorStatusPolicy() { }

    public static void configure(XCANMotorController motor, Usage usage) {
        if (!(motor instanceof CANTalonFxWpiAdapter adapter)) {
            log.debug("TalonFX status policy does not apply to {}", motor.getClass().getSimpleName());
            return;
        }

        configure(adapter.getInternalTalonFx(), usage, motor.busId.id());
    }

    static void configure(TalonFX talon, Usage usage, String bus) {
        String device = "TalonFX " + talon.getDeviceID() + " on " + bus;
        var version = talon.getVersion(false);
        BaseStatusSignal[] protectedSignals = {
            talon.getRotorPosition(false), talon.getRotorVelocity(false), talon.getMotorVoltage(false),
            talon.getStatorCurrent(false), talon.getDutyCycle(false), version
        };
        double[] frequencies = {usage.rotorHz, usage.rotorHz, 4, usage.currentHz, 4, 10};
        for (int i = 0; i < protectedSignals.length; i++) {
            var signal = protectedSignals[i];
            double frequency = frequencies[i];
            applyUntilAcknowledged(device + " " + signal.getName() + " frequency",
                    () -> signal.setUpdateFrequency(frequency, CONFIG_TIMEOUT_SECONDS));
        }
        applyUntilAcknowledged(device + " unused status optimization",
                () -> talon.optimizeBusUtilization(4, CONFIG_TIMEOUT_SECONDS));

        for (int i = 0; i < protectedSignals.length; i++) {
            var signal = protectedSignals[i];
            double appliedHz = signal.getAppliedUpdateFrequency();
            if (!Double.isFinite(appliedHz) || appliedHz < frequencies[i]) {
                throw new IllegalStateException(device + " " + signal.getName() + " applied frequency "
                        + appliedHz + " is below requested " + frequencies[i]);
            }
            signals.put(signal, new SignalPolicy(device + " Status Signal " + signal.getName(), appliedHz, appliedHz < 50 && signal != version));
            Logger.recordOutput("CANStatus/" + bus + "/" + talon.getDeviceID() + "/" + signal.getName() + "Hz", appliedHz);
            log.info("{} {} applied status rate: {} Hz", device, signal.getName(), appliedHz);
        }
    }

    static void applyUntilAcknowledged(String setting, Supplier<StatusCode> action) {
        applyUntilAcknowledged(setting, action, () -> {
            try {
                Thread.sleep(100);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Status configuration interrupted: " + setting, exception);
            }
        });
    }

    static void applyUntilAcknowledged(String setting, Supplier<StatusCode> action, Runnable retryDelay) {
        for (long attempt = 1; ; attempt++) {
            if (Thread.currentThread().isInterrupted()) {
                throw new IllegalStateException("Status configuration interrupted: " + setting);
            }
            var status = action.get();
            if (status.isOK()) {
                return;
            }
            if (attempt == 1 || attempt % 10 == 0) {
                log.error("{} failed: {} (attempt {}). Startup is waiting for acknowledgment.", setting, status, attempt);
            }
            retryDelay.run();
        }
    }

    public static boolean hasConfiguredSignals(BaseStatusSignal[] requestedSignals) {
        for (var signal : requestedSignals) {
            if (signals.containsKey(signal)) {
                return true;
            }
        }
        return false;
    }

    public static StatusCode refreshConfiguredSignals(BaseStatusSignal[] requestedSignals) {
        StatusCode result = StatusCode.OK;
        for (var signal : requestedSignals) {
            ((StatusSignal<?>) signal).refresh(false);
            var status = signal.getStatus();
            if (!status.isOK()) {
                if (result.isOK()) {
                    result = status;
                }
                var policy = signals.get(signal);
                boolean suppress = policy != null && shouldSuppressStale(status, policy.intentionallySlow(),
                        policy.frequencyHz(), signal.getTimestamp().getLatency());
                if (!suppress) {
                    ErrorReportingJNI.reportStatusCode(status.value, policy == null ? signal.getName() : policy.location());
                }
            }
        }
        return result;
    }

    static boolean shouldSuppressStale(StatusCode status, boolean intentionallySlow, double frequencyHz, double latencySeconds) {
        if (status != StatusCode.CanMessageStale || !intentionallySlow || !Double.isFinite(latencySeconds)) {
            return false;
        }
        return latencySeconds >= 0 && latencySeconds <= 2 / frequencyHz;
    }
}
