package competition.aspects;

import com.ctre.phoenix6.BaseStatusSignal;
import com.ctre.phoenix6.StatusCode;
import competition.subsystems.MotorStatusPolicy;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;

@Aspect
public class MotorStatusSignalRefresh {
    // The published adapter's batch refresh reports stale warnings before callers can inspect individual statuses.
    @Around("call(* com.ctre.phoenix6.BaseStatusSignal.refreshAll(..))"
            + " && within(xbot.common.controls.actuators.wpi_adapters.CANTalonFxWpiAdapter) && args(signals)")
    public StatusCode refreshMotorSignals(ProceedingJoinPoint joinPoint, BaseStatusSignal[] signals) throws Throwable {
        if (!MotorStatusPolicy.hasConfiguredSignals(signals)) {
            return (StatusCode) joinPoint.proceed();
        }
        return MotorStatusPolicy.refreshConfiguredSignals(signals);
    }
}
