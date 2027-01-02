package campus.trade;

import static campus.trade.Db.*;
import static campus.trade.IntentService.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class QueuePolicyTest {
  final Row queue = row("acceptanceMode", "排队接单");
  final Row head = row("buyerId", 1, "status", "协商中");

  @Test
  void directConsultation() {
    assertNull(selectEligible(queue, List.of(), 2, false));
    assertThrows(Fault.class, () -> selectEligible(queue, List.of(head), 2, false));
  }

  @Test
  void headKeepsPriority() {
    var list = List.of(head, row("buyerId", 2, "status", "待处理"));
    assertThrows(Fault.class, () -> selectEligible(queue, list, 2, true));
    assertSame(head, selectEligible(queue, list, 1, false));
  }

  @Test
  void acceptedBeforeConversion() {
    Row free = row("acceptanceMode", "自主选择");
    var list = List.of(head, row("buyerId", 2, "status", "待处理"));
    assertSame(list.get(1), selectEligible(free, list, 2, true));
    assertThrows(Fault.class, () -> selectEligible(free, list, 2, false));
  }
}
