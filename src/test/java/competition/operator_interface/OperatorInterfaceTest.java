package competition.operator_interface;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import competition.BaseCompetitionTest;
import edu.wpi.first.wpilibj.MockXboxControllerAdapter;

public class OperatorInterfaceTest extends BaseCompetitionTest {
    @Test
    public void testDriverGamepadOverridesDemoGamepad() {
        OperatorInterface oi = getInjectorComponent().operatorInterface();
        var driver = (MockXboxControllerAdapter) oi.driverGamepad;

        assertSame(oi.demoGamepad, oi.getActiveDriveGamepad());

        driver.setLeftStick(0, 0.5);
        assertSame(oi.driverGamepad, oi.getActiveDriveGamepad());

        driver.setLeftStick(0, 0);
        driver.setRightTrigger(0.5);
        assertSame(oi.driverGamepad, oi.getActiveDriveGamepad());
    }

    @Test
    public void testDemoGamepadDrivesAtReducedPower() {
        OperatorInterface oi = getInjectorComponent().operatorInterface();
        var driver = (MockXboxControllerAdapter) oi.driverGamepad;
        var demo = (MockXboxControllerAdapter) oi.demoGamepad;

        assertEquals(1.0, oi.getDrivePowerScale(), 0.001);

        demo.setLeftStick(0, 0.5);
        assertEquals(oi.demoDrivePowerScale.get(), oi.getDrivePowerScale(), 0.001);
        assertTrue(oi.getDrivePowerScale() < 1.0);

        driver.setLeftStick(0, 0.5);
        assertEquals(1.0, oi.getDrivePowerScale(), 0.001);
    }

    @Test
    public void testOperatorOverridesDemoManualIntakeDeploy() {
        OperatorInterface oi = getInjectorComponent().operatorInterface();
        var operator = (MockXboxControllerAdapter) oi.operatorGamepad;
        var demo = (MockXboxControllerAdapter) oi.demoGamepad;

        assertEquals(0.0, oi.getManualIntakeDeployInput(), 0.001);

        demo.setRightStick(0, 0.5);
        double demoInput = oi.getManualIntakeDeployInput();
        assertTrue(demoInput != 0);

        operator.setLeftStick(0, -0.5);
        assertEquals(-demoInput, oi.getManualIntakeDeployInput(), 0.001);
    }
}
