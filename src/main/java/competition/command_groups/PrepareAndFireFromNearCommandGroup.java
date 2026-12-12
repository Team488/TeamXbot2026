package competition.command_groups;

import competition.subsystems.pose.TrajectoriesCalculation;
import xbot.common.command.BaseParallelCommandGroup;

import javax.inject.Inject;

public class PrepareAndFireFromNearCommandGroup extends BaseParallelCommandGroup {

    @Inject
    public PrepareAndFireFromNearCommandGroup(PrepareToShootCommandGroup prepareToShootCommandGroup,
                                              IntakeSlowlyAndFireWhenReady intakeSlowlyAndFireWhenReady) {
        prepareToShootCommandGroup.setPresetLocation(TrajectoriesCalculation.PresetShootingDistance.NEAR);

        this.addCommands(prepareToShootCommandGroup, intakeSlowlyAndFireWhenReady);
    }
}
