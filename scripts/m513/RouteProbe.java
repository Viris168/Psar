package com.psar.ai.service.chat;

import com.psar.ai.config.AiProperties;
import com.psar.ai.service.cost.CostLedger;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.io.*;
import java.util.*;

public class RouteProbe {
    public static void main(String[] args) {
        var rows = new BufferedReader(new InputStreamReader(System.in)).lines().toList();
        if (rows.size()!=30) throw new IllegalArgumentException("Expected 30 matched turns");
        for (String arm:List.of("A","B","C")) {
            var db = new DriverManagerDataSource("jdbc:h2:mem:m513");
            var ai = new AiProperties(true, AiProperties.Provider.DEEPSEEK, null,"fixture","deepseek-v4-pro",
                "embedding",null,java.time.Duration.ofSeconds(5),1024,1000,20,4,8,6,8192,4,2);
            new ApplicationContextRunner().withUserConfiguration(CostLedger.class)
                .withBean(AiProperties.class,()->ai)
                .withBean(JdbcTemplate.class,()->new JdbcTemplate(db))
                .withBean(DataSourceTransactionManager.class,()->new DataSourceTransactionManager(db))
                .withPropertyValues("app.ai.cost.paid-enabled=false","app.ai.cost.local-replies-enabled="+!arm.equals("A"),
                    "app.ai.cost.adaptive-output-enabled="+!arm.equals("A"))
                .run(ctx->{
                    var ledger=ctx.getBean(CostLedger.class);
                    int bypass=0, total=0;
                    var risk=new ArrayList<String>();
                    var removed=java.math.BigDecimal.ZERO;
                    for(var row:rows) {
                        var p=row.split("\\t");
                        if(ledger.localRepliesEnabled() && LocalReplies.answer(p[2],p[1])!=null) {
                            bypass++;
                            removed=removed.add(new java.math.BigDecimal(p[4]));
                        } else {
                            int cap=ledger.outputTokens(OutputBudget.classify(p[2]));
                            total+=cap;
                            if(Integer.parseInt(p[3])>cap) risk.add(p[0]+" ("+p[3]+">"+cap+")");
                        }
                    }
                    System.out.printf("%s local=%d remaining=%d sum_caps=%d above_cap=%s removed_peak_usd=%s%n",
                        arm,bypass,rows.size()-bypass,total,risk,removed);
                });
        }
    }
}
