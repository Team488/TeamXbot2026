package competition.subsystems.drive.commands;

import competition.operator_interface.OperatorInterface;
import competition.subsystems.drive.DriveSubsystem;
import edu.wpi.first.math.geometry.Rotation2d;
import edu.wpi.first.math.geometry.Translation2d;
import edu.wpi.first.wpilibj.DriverStation;
import xbot.common.controls.sensors.XXboxController;
import xbot.common.controls.sensors.XGyro;
import xbot.common.logic.HumanVsMachineDecider;
import xbot.common.logic.HumanVsMachineDecider.HumanVsMachineDeciderFactory;
import xbot.common.subsystems.drive.swerve.SwerveSuggestedRotation;
import xbot.common.subsystems.drive.swerve.SwerveDriveRotationAdvisor;
import competition.subsystems.pose.PoseSubsystem;
import xbot.common.command.BaseCommand;
import xbot.common.math.MathUtils;
import xbot.common.math.XYPair;
import xbot.common.properties.DoubleProperty;
import xbot.common.properties.Property;
import xbot.common.properties.PropertyFactory;
import xbot.common.subsystems.drive.control_logic.HeadingModule;
import xbot.common.subsystems.drive.control_logic.HeadingModule.HeadingModuleFactory;

import javax.inject.Inject;

public class SwerveDriveWithJoysticksCommand extends BaseCommand {

    OperatorInterface oi;
    DriveSubsystem drive;
    PoseSubsystem pose;
    HeadingModule headingModule;

    XGyro xGyro;

    final DoubleProperty overallDrivingPowerScale;
    final DoubleProperty overallTurningPowerScale;
    final DoubleProperty precisionTranslationScale;
    final DoubleProperty extremePrecisionTranslationScale;
    final DoubleProperty precisionRotationScale;

    SwerveDriveRotationAdvisor advisor;
    HumanVsMachineDecider hvmDecider;

    @Inject
    public SwerveDriveWithJoysticksCommand(
            OperatorInterface oi, DriveSubsystem drive, PoseSubsystem pose, PropertyFactory pf,
            HeadingModuleFactory headingModuleFactory, HumanVsMachineDeciderFactory hvmFactory,
            SwerveDriveRotationAdvisor.Factory advisorFactory
    ) {
        pf.setPrefix(this);
        this.drive = drive;
        this.xGyro = pose.imu;
        this.pose = pose;
        this.oi = oi;
        this.headingModule = headingModuleFactory.create(drive.getRotateToHeadingPid());
        this.hvmDecider = hvmFactory.create(pf.getPrefix());
        this.advisor = advisorFactory.create(hvmDecider);
        this.advisor.setSnappingZoneCount(4);
        pf.setDefaultLevel(Property.PropertyLevel.Important);
        this.overallDrivingPowerScale = pf.createPersistentProperty("DrivingPowerScale", 1.0);
        this.overallTurningPowerScale = pf.createPersistentProperty("TurningPowerScale", 1.0);
        this.precisionTranslationScale = pf.createPersistentProperty("PrecisionTranslationScale", 0.1);
        this.extremePrecisionTranslationScale = pf.createPersistentProperty(
                "ExtremePrecisionTranslationScale", 0.15);
        precisionRotationScale = pf.createPersistentProperty("PrecisionRotationScale", 0.2);

        this.addRequirements(drive);
    }

    @Override
    public void initialize() {
        super.initialize();
        log.info("Initializing");
        advisor.resetDecider();
        drive.setDesiredHeading(pose.getCurrentHeading().getDegrees());
    }

    @Override
    public void execute() {
        XXboxController gamepad = oi.getActiveDriveGamepad();

        // Get raw human translate and rotation intents
        XYPair translationIntent = getRawHumanTranslationIntent(gamepad);
        double rawRotationIntent = getRawHumanRotationIntent(gamepad);

        // Process the translation intent
        translationIntent = getSuggestedTranslationIntent(translationIntent);

        // Checks snapping to side or other rotation features to get suggested intent
        double rotationIntent = getSuggestedRotationIntent(gamepad, rawRotationIntent);

        if (!drive.isUnlockFullDrivePowerActive()) {
            translationIntent = translationIntent.scale(overallDrivingPowerScale.get());
            rotationIntent *= overallTurningPowerScale.get();
        }

        double powerScale = oi.getDrivePowerScale();
        translationIntent = translationIntent.scale(powerScale);
        rotationIntent *= powerScale;

        // Field oriented drive will process the actual swerve movements for us
        drive.fieldOrientedDrive(
                translationIntent,
                rotationIntent,
                pose.getCurrentHeading().getDegrees(),
                new XYPair(0,0)
        );

        aKitLog.record("HumanTranslationIntentX", translationIntent.x);
        aKitLog.record("HumanTranslationIntentY", translationIntent.y);
        aKitLog.record("HumanRotationIntent", rawRotationIntent);
    }

    private XYPair getRawHumanTranslationIntent(XXboxController gamepad) {
        double xIntent = MathUtils.deadband(gamepad.getLeftVector().getX(), 0.15);
        double yIntent = MathUtils.deadband(gamepad.getLeftVector().getY(), 0.15);

        XYPair translationIntent = new XYPair(xIntent, yIntent);

        if (DriverStation.getAlliance().orElse(DriverStation.Alliance.Blue) == DriverStation.Alliance.Red) {
            translationIntent.rotate(180);
        }

        // We have to rotate -90 degrees to fix some alignment issues
        return translationIntent.rotate(-90);
    }

    private double getRawHumanRotationIntent(XXboxController gamepad) {
        // Deadband is to prevent buggy joysticks/triggers
        double rotateLeftIntent = MathUtils.deadband(gamepad.getLeftTrigger(), 0.05);
        double rotateRightIntent = MathUtils.deadband(gamepad.getRightTrigger(), 0.05);

        // Merge the two trigger values together in case of conflicts
        // Rotate left = positive, right = negative
        return rotateLeftIntent - rotateRightIntent;
    }

    public double getSuggestedRotationIntent(XXboxController gamepad, double triggerRotateIntent) {
        // Checks the right joystick input to see if we want to snap to a certain side
        // Apparently, we need to invert the x input here as it has been inverted for other commands already
        // And of course, we must rotate -90 (similar to how we got raw translation) for default alignment
        Translation2d joystickInput;
        if ((xGyro != null && xGyro.isBroken()) || gamepad == oi.demoGamepad) {
            joystickInput = new Translation2d();
        } else {
            joystickInput = gamepad.getRightVector();
        }
        Translation2d processedInput = new Translation2d(
                -joystickInput.getX(),
                joystickInput.getY()
        ).rotateBy(Rotation2d.fromDegrees(-90));

        SwerveSuggestedRotation suggested = advisor.getSuggestedRotationValue(processedInput, triggerRotateIntent);
        return processSuggestedRotationValueIntoPower(suggested);
    }

    private XYPair getSuggestedTranslationIntent(XYPair intent) {
        // Process translation: normalize & scale translationIntent, prevent diagonal movement being faster
        // This is needed even if isUnlockFullDrivePowerActive == true
        if (intent.getMagnitude() != 0) {
            double x = intent.x;
            double y = intent.y;

            // Normalize the intent
            intent = intent.scale(1 / intent.getMagnitude());

            // Scale the intent so that it reflects on how far the joystick is (assuming the values are -1 to 1)
            // (So that it will not always be the same speed as long as magnitude is > 1)
            intent = intent.scale(Math.abs(x), Math.abs(y));
        }

        if (!drive.isUnlockFullDrivePowerActive()) {
            // Scale translationIntent if precision modes active, values from XBot2024 repository
            if (drive.isExtremePrecisionTranslationActive()) {
                intent = intent.scale(extremePrecisionTranslationScale.get());
            } else if (drive.isPrecisionTranslationActive()) {
                intent = intent.scale(precisionTranslationScale.get());
            }
        }
        return intent;
    }

    private double processSuggestedRotationValueIntoPower(SwerveSuggestedRotation suggested) {
        return switch (suggested.type) {
            case DesiredHeading -> headingModule.calculateHeadingPower(suggested.value);
            case HumanControlHeadingPower -> {
                if (drive.isPrecisionRotationActive()) {
                    yield suggested.value *= precisionRotationScale.get();
                } else {
                    yield suggested.value;
                }
            }
        };
    }
}