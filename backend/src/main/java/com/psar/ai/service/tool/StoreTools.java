package com.psar.ai.service.tool;

import com.psar.ai.service.action.Proposals.*;
import com.psar.common.exception.BadRequestException;
import com.psar.common.exception.ForbiddenException;
import com.psar.inventory.service.StockService;
import com.psar.loyalty.service.PointsService;
import com.psar.order.dto.request.ReportGrouping;
import com.psar.order.dto.request.ReportRange;
import com.psar.order.service.SalesReportService;
import com.psar.order.service.orders.OrderService;
import com.psar.promotion.service.PublicPromotionService;
import com.psar.subscription.service.MySubscriptionService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Pattern;

import static com.psar.ai.service.tool.Actor.Capability.*;

@Service
@RequiredArgsConstructor
public class StoreTools {
    private final Actor.Resolver actors;
    private final CatalogSearch catalog;
    private final com.psar.catalog.service.PublicProductAliasService publicAliases;
    private final PublicPromotionService promotions;
    private final OrderService orders;
    private final PointsService points;
    private final MySubscriptionService subscriptions;
    private final StockService stock;
    private final SalesReportService reports;
    private final Clock clock;

    public record Request(Actor.Capability capability, String argument, Draft draft) {
        public void authorize(Actor actor) {
            if (!actor.allows(capability)) throw new ForbiddenException("Tool unavailable");
        }
    }

    private static final Pattern DATES = Pattern.compile("(?:sales|ការលក់) (\\d{4}-\\d{2}-\\d{2}) (?:to |ដល់ )?(\\d{4}-\\d{2}-\\d{2})");
    private static final Pattern ORDER = Pattern.compile("(?:order|order status|my order|ស្ថានភាពបញ្ជាទិញ) ([a-f0-9-]{36})");
    private static final PageRequest FIRST = PageRequest.of(0,5);

    private static UUID uuid(String value) {
        UUID id = UUID.fromString(value);
        if (!id.toString().equalsIgnoreCase(value)) throw new IllegalArgumentException();
        return id;
    }

    /** The grammar has no actor, price, confirmation or arbitrary tool parameter. */
    public static Request parse(String text) {
        var term = CatalogSearch.term(text);
        if (term.isPresent()) return new Request(PRODUCTS,term.get(),null);
        var q = text.toLowerCase(Locale.ROOT).strip().replaceAll("[?？]$","").replaceAll("\\s+"," ");
        if (q.startsWith("propose purchase") || q.startsWith("ស្នើទិញ")) {
            try {
                String[] tokens = q.replaceFirst("^(propose purchase|ស្នើទិញ) ","").split(" ");
                if (tokens.length < 3 || tokens.length > 41 || tokens.length%2 == 0) throw new IllegalArgumentException();
                var lines = new ArrayList<Line>();
                for (int i=1; i<tokens.length; i+=2) {
                    if (!tokens[i+1].matches("[1-9][0-9]{0,6}")) throw new IllegalArgumentException();
                    lines.add(new Line(uuid(tokens[i]),Integer.parseInt(tokens[i+1])));
                }
                return new Request(PURCHASE_PROPOSAL,"",new Draft(uuid(tokens[0]),lines));
            } catch (IllegalArgumentException e) {
                throw new BadRequestException("Expected supplier UUID followed by product UUID and quantity pairs");
            }
        }
        var dates = DATES.matcher(q);
        if (dates.matches()) return new Request(SALES,dates.group(1)+" "+dates.group(2),null);
        var order = ORDER.matcher(q);
        if (order.matches()) {
            try { return new Request(OWN_ORDERS,uuid(order.group(1)).toString(),null); }
            catch (IllegalArgumentException e) { throw new BadRequestException("Invalid order ID"); }
        }
        var capability = switch (q) {
            case "promotions","show promotions","what promotions are running","current promotions","ប្រូម៉ូសិន","ការផ្តល់ជូន" -> PROMOTIONS;
            case "my points","my loyalty points","how many points do i have","ពិន្ទុរបស់ខ្ញុំ" -> POINTS;
            case "my orders","show me my orders","where is my order","show my orders","my order status","ការបញ្ជាទិញរបស់ខ្ញុំ" -> OWN_ORDERS;
            case "my subscription","my membership","am i a member","សមាជិកភាពរបស់ខ្ញុំ" -> SUBSCRIPTION;
            case "low stock","what is low on stock","show low stock","ស្តុកទាប" -> LOW_STOCK;
            case "sales","sales this month","ការលក់" -> SALES;
            default -> null;
        };
        return capability == null ? null : new Request(capability,"",null);
    }

    public String answer(Actor identity, Request request, String language) {
        request.authorize(identity);
        return Tool.<Request,String>guarded(actors,request.capability(),(actor,r) -> {
            if (!actor.equals(identity)) throw new ForbiddenException("Conversation access changed");
            return read(actor,r,"km".equals(language));
        }).execute(identity,request);
    }

    public record OrderFact(String orderNo, String status, LocalDate deliveredOn, Optional<String> publicProduct) {
        public String conciseSummary(boolean km) {
            return km && deliveredOn != null && "DELIVERED".equals(status)
                    ? LocalizedOrderStatus.compactDelivery(orderNo, deliveredOn) : summary(km);
        }

        public String summary(boolean km) {
            return LocalizedOrderStatus.format(orderNo, status, deliveredOn, km);
        }
    }

    public OrderFact ownedOrder(Actor identity, UUID id) {
        return Tool.<UUID,OrderFact>guarded(actors,OWN_ORDERS,(actor,orderId)->{
            if (!actor.equals(identity)) throw new ForbiddenException("Conversation access changed");
            return orderFact(actor,orderId,true);
        }).execute(identity,id);
    }

    private OrderFact orderFact(Actor actor, UUID id, boolean includeProduct) {
        var order=orders.getMine(actor.userId(),id);
        LocalDate deliveredOn = LocalizedOrderStatus.deliveryDate(order.timeline());
        var items=order.items();
        var product=Optional.<String>empty();
        if (includeProduct && items!=null && items.size()==1) {
            var line=items.getFirst();
            // Resolve only after the ownership-guarded read. The original order
            // snapshot (including its SKU if inactive) is never a policy query.
            if (line.sku()!=null && !line.sku().isBlank()) {
                try {
                    var matches=publicAliases.find(line.sku()).stream()
                            .filter(a->line.sku().equalsIgnoreCase(a.sku())).toList();
                    if (matches.size()==1) {
                        var alias=matches.getFirst();
                        product=Optional.of(alias.sku()+" "+alias.name());
                    }
                } catch (RuntimeException unavailable) {
                    // Do not lose the verified order status if the public catalog is unavailable.
                }
            }
            if (product.isEmpty()) product=com.psar.ai.service.rag.PolicyVocabulary.publicProduct(line.productName());
        }
        return new OrderFact(order.orderNo(),order.status(),deliveredOn,product);
    }

    private String read(Actor actor, Request r, boolean km) {
        var id = actor.userId();
        String empty = km ? "មិនមានលទ្ធផលទេ។" : "No matching results.";
        return switch (r.capability()) {
            case PRODUCTS -> catalog.answer(actor,r.argument(),km ? "km" : "en");
            case PROMOTIONS -> {
                var rows = promotions.listRunning(FIRST).content();
                yield rows.isEmpty() ? empty : String.join("\n",rows.stream().map(p -> p.name()
                        + (p.membersOnly() ? (km ? " (សមាជិក)" : " (members only)") : "")
                        + (p.endsAt()==null ? "" : (km ? " ដល់ " : " until ") + p.endsAt().atZone(ReportRange.SHOP).toLocalDate())).toList());
            }
            case OWN_ORDERS -> {
                if (!r.argument().isEmpty()) {
                    yield orderFact(actor,UUID.fromString(r.argument()),false).conciseSummary(km);
                }
                var rows = orders.listMine(id,null,FIRST).content();
                yield rows.isEmpty() ? empty : String.join("\n",rows.stream()
                        .map(o -> LocalizedOrderStatus.format(o.orderNo(),o.status(),null,km)).toList());
            }
            case POINTS -> (km ? "ពិន្ទុរបស់អ្នក " : "Your points balance is ") + points.myPoints(id).balance();
            case SUBSCRIPTION -> {
                var sub = subscriptions.me(id);
                yield sub.member() ? (km ? "សមាជិកសកម្ម " : "Active membership · ") + sub.planName()
                        : (km ? "គ្មានសមាជិកភាពសកម្មទេ។" : "No active membership.");
            }
            case LOW_STOCK -> {
                var rows = stock.lowStock(FIRST).content();
                yield rows.isEmpty() ? empty : String.join("\n",rows.stream().map(p -> p.name()+" ("+p.sku()+") — "
                        +p.quantity()+(km ? " អប្បបរមា " : " remaining, minimum ")+p.minStock()).toList());
            }
            case SALES -> {
                ReportRange range;
                try {
                    var dates = r.argument().split(" ");
                    range = r.argument().isEmpty() ? ReportRange.monthToDate(clock)
                            : new ReportRange(LocalDate.parse(dates[0]),LocalDate.parse(dates[1]));
                } catch (java.time.DateTimeException e) { throw new BadRequestException("Invalid report dates"); }
                var total = reports.sales(range,ReportGrouping.DAY);
                yield range.from()+" – "+range.to()+" · "+total.deliveredOrders()
                        +(km ? " ការបញ្ជាទិញបានដឹកជញ្ជូន · USD " : " delivered orders · USD ")+total.revenueUsd().toPlainString();
            }
            case PURCHASE_PROPOSAL -> km ? "សូមពិនិត្យសំណើក្នុងផ្ទាំងគ្រប់គ្រង។ មិនទាន់មានការទិញទេ។"
                    : "Review this proposal under Purchase approvals in admin. No order has been placed.";
            default -> throw new ForbiddenException("Unsupported tool");
        };
    }
}
