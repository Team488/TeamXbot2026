package competition.subsystems;

import competition.BaseCompetitionTest;
import competition.aspects.MotorStatusSignalRefresh;
import competition.electrical_contract.Contract2026;
import competition.electrical_contract.ElectricalContract;
import competition.electrical_contract.Hardware;
import competition.electrical_contract.UnitTestCompetitionContract;
import competition.subsystems.climber.ClimberSubsystem;
import competition.subsystems.collector_intake.CollectorSubsystem;
import competition.subsystems.hopper_roller.HopperRollerSubsystem;
import competition.subsystems.intake_deploy.IntakeDeploySubsystem;
import competition.subsystems.shooter.ShooterSubsystem;
import competition.subsystems.shooter_feeder.ShooterFeederSubsystem;
import competition.subsystems.shooter_feeder.commands.WaitForShootingFinished;
import com.ctre.phoenix6.BaseStatusSignal;
import com.ctre.phoenix6.StatusCode;
import com.ctre.phoenix6.hardware.TalonFX;
import com.ctre.phoenix6.hardware.Pigeon2;
import org.junit.Test;
import org.mockito.Mockito;
import xbot.common.controls.actuators.XCANMotorController;
import xbot.common.controls.sensors.XAbsoluteEncoder;
import xbot.common.controls.sensors.XDigitalInput;
import xbot.common.resiliency.DeviceHealth;
import org.aspectj.lang.ProceedingJoinPoint;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static edu.wpi.first.units.Units.Amps;
import static edu.wpi.first.units.Units.RPM;
import static edu.wpi.first.units.Units.Rotations;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

public class MotorStatusPolicyTest extends BaseCompetitionTest {
    private XCANMotorController.XCANMotorControllerFactory trackingFactory(List<XCANMotorController> motors) {
        return (info, prefix, pidPrefix, defaults) -> {
            var motor = Mockito.mock(XCANMotorController.class);
            Mockito.when(motor.getHealth()).thenReturn(DeviceHealth.Healthy);
            Mockito.when(motor.getVelocity()).thenReturn(RPM.zero());
            Mockito.when(motor.getCurrent()).thenReturn(Amps.zero());
            motors.add(motor);
            return motor;
        };
    }

    @Test
    public void telemetryPolicyDoesNotChangeOnboardVelocityTargets() {
        var motors = new ArrayList<XCANMotorController>();
        var factory = trackingFactory(motors);
        var contract = new UnitTestCompetitionContract();
        var pf = getInjectorComponent().propertyFactory();
        var collector = new CollectorSubsystem(contract, factory, pf);
        var hopper = new HopperRollerSubsystem(contract, factory, pf);
        var feeder = new ShooterFeederSubsystem(contract, factory, pf);
        collector.intakeVelocity();
        hopper.setCollectPower();
        feeder.fireVelocity();
        collector.periodic();
        hopper.periodic();
        feeder.periodic();

        assertEquals(3, motors.size());
        for (var motor : motors) {
            verify(motor, never()).setPositionAndVelocityUpdateFrequency(any());
            verify(motor).setVelocityTarget(any());
        }
    }

    @Test
    public void shooterRetainsVelocityFeedbackAndHealthFiltering() {
        var motors = new ArrayList<XCANMotorController>();
        var shooter = new ShooterSubsystem(trackingFactory(motors),
                new UnitTestCompetitionContract(), getInjectorComponent().propertyFactory());
        for (var motor : motors) {
            Mockito.when(motor.getVelocity()).thenReturn(RPM.of(3000));
        }
        assertEquals(3000, shooter.getCurrentValue().in(RPM), 0.001);
        shooter.runMotorsAtVelocity(RPM.of(3500));
        for (var motor : motors) {
            verify(motor).setVelocityTarget(RPM.of(3500));
        }
        Mockito.when(motors.get(0).getHealth()).thenReturn(DeviceHealth.Unhealthy);
        Mockito.when(motors.get(0).getVelocity()).thenReturn(RPM.zero());
        assertEquals(3000, shooter.getCurrentValue().in(RPM), 0.001);
    }

    @Test
    public void feederCurrentStillDrivesShotCompletion() {
        var motors = new ArrayList<XCANMotorController>();
        var pf = getInjectorComponent().propertyFactory();
        var feeder = new ShooterFeederSubsystem(new UnitTestCompetitionContract(), trackingFactory(motors), pf);
        var command = new WaitForShootingFinished(feeder, pf);
        var motor = motors.get(0);
        command.initialize();
        command.execute();
        assertFalse(command.isFinished());
        Mockito.doReturn(Amps.of(15)).when(motor).getCurrent();
        command.execute();
        assertFalse(command.isFinished());
        Mockito.doReturn(Amps.zero()).when(motor).getCurrent();
        getInjectorComponent().settableTimerImplementation().advanceTimeInSecondsBy(0.6);
        command.execute();
        assertTrue(command.isFinished());
    }

    @Test
    public void mockDeployAndClimberDoNotInvokeUncheckedLibraryRateSetter() {
        var motors = new ArrayList<XCANMotorController>();
        var contract = new UnitTestCompetitionContract();
        var pf = getInjectorComponent().propertyFactory();
        var encoderFactory = Mockito.mock(XAbsoluteEncoder.XAbsoluteEncoderFactory.class);
        var digitalFactory = Mockito.mock(XDigitalInput.XDigitalInputFactory.class);
        Mockito.when(encoderFactory.create(any(), any())).thenReturn(Mockito.mock(XAbsoluteEncoder.class));
        Mockito.when(digitalFactory.create(any(), any())).thenReturn(Mockito.mock(XDigitalInput.class));
        var deploy = new IntakeDeploySubsystem(trackingFactory(motors),
                encoderFactory, contract, pf);
        var climber = new ClimberSubsystem(trackingFactory(motors), contract, pf, digitalFactory);
        verify(deploy.intakeDeployMotor, never()).setPositionAndVelocityUpdateFrequency(any());
        verify(climber.climberMotorRight, never()).setPositionAndVelocityUpdateFrequency(any());
        verify(climber.climberMotorLeft, never()).setPositionAndVelocityUpdateFrequency(any());
    }

    @Test
    public void absentHardwareDoesNotConfigureOrCreateMotors() {
        ElectricalContract contract = new Contract2026(EnumSet.noneOf(Hardware.class)) { };
        var motors = new ArrayList<XCANMotorController>();
        var factory = trackingFactory(motors);
        var pf = getInjectorComponent().propertyFactory();
        new CollectorSubsystem(contract, factory, pf);
        new HopperRollerSubsystem(contract, factory, pf);
        new ShooterFeederSubsystem(contract, factory, pf);
        new ShooterSubsystem(factory, contract, pf);
        new IntakeDeploySubsystem(factory, Mockito.mock(XAbsoluteEncoder.XAbsoluteEncoderFactory.class), contract, pf);
        new ClimberSubsystem(factory, contract, pf, Mockito.mock(XDigitalInput.XDigitalInputFactory.class));
        assertTrue(motors.isEmpty());
    }

    @Test(timeout = 15000)
    public void nativePolicyProtectsConsumedSignalsWhileOptimizingUnusedFrames() {
        int id = 60;
        for (var usage : MotorStatusPolicy.Usage.values()) {
            try (var talon = new TalonFX(id++)) {
                MotorStatusPolicy.configure(talon, usage, "rio");
                double rotorHz = usage == MotorStatusPolicy.Usage.CONTROL_FEEDBACK ? 50 : 4;
                double currentHz = usage == MotorStatusPolicy.Usage.CURRENT_FEEDBACK ? 50 : 4;
                assertTrue(talon.getRotorPosition(false).getAppliedUpdateFrequency() >= rotorHz);
                assertTrue(talon.getRotorVelocity(false).getAppliedUpdateFrequency() >= rotorHz);
                assertTrue(talon.getStatorCurrent(false).getAppliedUpdateFrequency() >= currentHz);
                assertTrue(talon.getMotorVoltage(false).getAppliedUpdateFrequency() >= 4);
                assertTrue(talon.getDutyCycle(false).getAppliedUpdateFrequency() >= 4);
                if (usage == MotorStatusPolicy.Usage.TELEMETRY) {
                    assertTrue(talon.getMotorVoltage(false).getAppliedUpdateFrequency() < 50);
                    assertTrue(talon.getDutyCycle(false).getAppliedUpdateFrequency() < 50);
                }
                assertTrue(talon.getVersion(false).getAppliedUpdateFrequency() >= 10);
                assertTrue(MotorStatusPolicy.hasConfiguredSignals(new BaseStatusSignal[]{
                    talon.getRotorPosition(false)
                }));
            }
        }
    }

    @Test(timeout = 15000)
    public void unusedPigeonRetainsVersionWhileSlowingUnusedOrientation() {
        try (var pigeon = new Pigeon2(57)) {
            UnusedPigeonStatusPolicy.configure(pigeon, "sim");
            assertTrue(pigeon.getVersion(false).getAppliedUpdateFrequency() >= 10);
            assertTrue(pigeon.getYaw(false).getAppliedUpdateFrequency() >= 4);
            assertTrue(pigeon.getYaw(false).getAppliedUpdateFrequency() < 50);
            assertTrue(pigeon.getPitch(false).getAppliedUpdateFrequency() < 50);
            assertTrue(pigeon.getRoll(false).getAppliedUpdateFrequency() < 50);
        }
    }

    @Test(timeout = 15000)
    public void selectiveRefreshAdvicePreservesNativeValuesAndStatuses() throws Throwable {
        try (var talon = new TalonFX(59)) {
            MotorStatusPolicy.configure(talon, MotorStatusPolicy.Usage.TELEMETRY, "sim");
            talon.getSimState().setSupplyVoltage(12);
            talon.getSimState().setRawRotorPosition(2);
            talon.getRotorPosition(false).waitForUpdate(1, false);
            var joinPoint = Mockito.mock(ProceedingJoinPoint.class);
            BaseStatusSignal[] signals = {talon.getRotorPosition(false), talon.getRotorVelocity(false),
                talon.getMotorVoltage(false), talon.getStatorCurrent(false)};
            var result = new MotorStatusSignalRefresh().refreshMotorSignals(joinPoint, signals);
            verify(joinPoint, never()).proceed();
            assertEquals(2, talon.getRotorPosition(false).getValue().in(Rotations), 0.001);
            StatusCode expected = StatusCode.OK;
            for (var signal : signals) {
                if (!signal.getStatus().isOK()) {
                    expected = signal.getStatus();
                    break;
                }
            }
            assertEquals(expected, result);
        }
    }

    @Test
    public void unconfiguredRefreshKeepsOriginalReportingPath() throws Throwable {
        try (var talon = new TalonFX(58)) {
            var joinPoint = Mockito.mock(ProceedingJoinPoint.class);
            Mockito.when(joinPoint.proceed()).thenReturn(StatusCode.RxTimeout);
            assertEquals(StatusCode.RxTimeout, new MotorStatusSignalRefresh().refreshMotorSignals(joinPoint,
                    new BaseStatusSignal[]{talon.getRotorPosition(false)}));
            verify(joinPoint).proceed();
        }
    }

    @Test
    public void staleSuppressionIsLimitedToIntentionallySlowSignalsWithinTheirCadence() {
        assertTrue(MotorStatusPolicy.shouldSuppressStale(StatusCode.CanMessageStale, true, 4, 0.24));
        assertFalse(MotorStatusPolicy.shouldSuppressStale(StatusCode.CanMessageStale, false, 4, 0.24));
        assertFalse(MotorStatusPolicy.shouldSuppressStale(StatusCode.CanMessageStale, true, 4, 0.6));
        assertFalse(MotorStatusPolicy.shouldSuppressStale(StatusCode.RxTimeout, true, 4, 0.24));
        assertFalse(MotorStatusPolicy.shouldSuppressStale(StatusCode.CanMessageStale, true, 4, Double.NaN));
    }

    @Test
    public void startupFrequencyConfigurationRetriesBeyondTheOldAttemptBudget() {
        var attempts = new AtomicInteger();
        MotorStatusPolicy.applyUntilAcknowledged("test status rate",
                () -> attempts.incrementAndGet() <= 12 ? StatusCode.RxTimeout : StatusCode.OK, () -> { });
        assertEquals(13, attempts.get());
    }

    @Test
    public void interruptedStatusConfigurationCannotReportStartupSuccess() {
        try {
            MotorStatusPolicy.applyUntilAcknowledged("test status rate", () -> StatusCode.RxTimeout,
                    () -> Thread.currentThread().interrupt());
            fail("Interrupted configuration must not succeed");
        } catch (IllegalStateException expected) {
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }
}
