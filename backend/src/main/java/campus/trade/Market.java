package campus.trade;

import static campus.trade.Db.*;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.context.annotation.*;
import org.springframework.http.*;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.*;
import org.springframework.web.bind.annotation.*;

@org.springframework.boot.autoconfigure.SpringBootApplication
@EnableScheduling
@EnableAsync
public class Market {
  public static void main(String[] args) {
    org.springframework.boot.SpringApplication.run(Market.class, args);
  }

  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }
}

enum Trade {
  待付款,
  待交接,
  待确认收货,
  取消处理中,
  异议处理中,
  已完成,
  已关闭,
  已取消
}

enum SaleListing {
  在售,
  已锁定,
  交易中,
  已售出
}

enum PendingPayment {
  待付款,
  已支付,
  支付失败,
  已超时,
  已取消
}

enum PurchaseIntent {
  待处理,
  协商中,
  已拒绝,
  已撤回,
  已关闭,
  已转交易
}

record Item(long itemId, long sellerId, int contentVersion) {}

record Conversation(long conversationId, long buyerId, long sellerId) {}

record CancellationRequest(long requestId, long tradeId) {}
