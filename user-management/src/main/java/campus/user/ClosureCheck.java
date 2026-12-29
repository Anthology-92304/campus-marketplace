package campus.user;

import java.util.List;

/** Each connected business subsystem reports outstanding obligations for this account. */
public interface ClosureCheck {
    List<String> blockers(long userId);
}
