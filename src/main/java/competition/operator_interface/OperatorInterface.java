package competition.operator_interface;

import javax.inject.Inject;
import javax.inject.Singleton;

import edu.wpi.first.math.MathUtil;
import xbot.common.controls.sensors.XXboxController;
import xbot.common.controls.sensors.XXboxController.XXboxControllerFactory;
import xbot.common.logging.RobotAssertionManager;
import xbot.common.properties.DoubleProperty;
import xbot.common.properties.Property;
import xbot.common.properties.PropertyFactory;

/**
 * This class is the glue that binds the controls on the physical operator interface to the commands and command groups
 * that allow control of the robot.
 */
@Singleton
public class OperatorInterface {
    public XXboxController driverGamepad;
    public XXboxController operatorGamepad;
    public XXboxController demoGamepad;
    public XXboxController setupDebugGamepad;

    final DoubleProperty driverDeadband;
    final DoubleProperty operatorDeadband;
    final DoubleProperty demoDrivePowerScale;

    @Inject
    public OperatorInterface(XXboxControllerFactory controllerFactory, RobotAssertionManager assertionManager,
                             PropertyFactory pf) {
        demoGamepad = controllerFactory.create(0);
        demoGamepad.setLeftInversion(false,true);
        demoGamepad.setRightInversion(true,true);

        driverGamepad = controllerFactory.create(1);
        driverGamepad.setLeftInversion(false, true);
        driverGamepad.setRightInversion(true, true);

        operatorGamepad = controllerFactory.create(2);
        operatorGamepad.setLeftInversion(false,true);
        operatorGamepad.setRightInversion(true,true);

        setupDebugGamepad = controllerFactory.create(3);
        setupDebugGamepad.setLeftInversion(false,true);
        setupDebugGamepad.setRightInversion(true,true);

        pf.setPrefix("OperatorInterface");
        pf.setDefaultLevel(Property.PropertyLevel.Debug);
        driverDeadband = pf.createPersistentProperty("Driver Deadband", 0.12);
        operatorDeadband = pf.createPersistentProperty("Operator Deadband", 0.15);
        demoDrivePowerScale = pf.createPersistentProperty("Demo Drive Power Scale", 0.4);
    }

    public double getDriverGamepadTypicalDeadband() {
        return driverDeadband.get();
    }

    public double getOperatorGamepadTypicalDeadband() {
        return operatorDeadband.get();
    }

    private static boolean isDriving(XXboxController gamepad) {
        return gamepad.getLeftVector().getNorm() > 0.15
                || gamepad.getRightVector().getNorm() > 0.15
                || gamepad.getLeftTrigger() > 0.05
                || gamepad.getRightTrigger() > 0.05;
    }

    public XXboxController getActiveDriveGamepad() {
        return isDriving(driverGamepad) ? driverGamepad : demoGamepad;
    }

    public double getDrivePowerScale() {
        return !isDriving(driverGamepad) && isDriving(demoGamepad) ? demoDrivePowerScale.get() : 1.0;
    }

    public double getManualIntakeDeployInput() {
        double operatorInput = MathUtil.applyDeadband(operatorGamepad.getLeftStickY(), getOperatorGamepadTypicalDeadband());
        return operatorInput != 0 ? operatorInput
                : MathUtil.applyDeadband(demoGamepad.getRightStickY(), getOperatorGamepadTypicalDeadband());
    }

    public void periodic() {
        driverGamepad.getRumbleManager().periodic();
        operatorGamepad.getRumbleManager().periodic();
    }
}
