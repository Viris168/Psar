package com.psar.catalog.service;

import com.psar.catalog.dto.response.PublicProductAlias;
import com.psar.catalog.entity.Category;
import com.psar.catalog.entity.Product;
import com.psar.catalog.repository.ProductRepository;
import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PublicAliasVisibilityTest {
    @Test void catalogQueryExcludesHiddenProductsCategoriesAndParents() throws Exception {
        String hql = ProductRepository.class.getMethod("findPublicAliases", Collection.class, Pageable.class)
                .getAnnotation(Query.class).value();
        try (var factory = new Configuration().addAnnotatedClass(Product.class).addAnnotatedClass(Category.class)
                .setProperty("hibernate.connection.url", "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL")
                .setProperty("hibernate.hbm2ddl.auto", "create-drop").buildSessionFactory();
             var session = factory.openSession()) {
            var tx = session.beginTransaction();
            session.createNativeMutationQuery("""
                    insert into categories (id,name,slug,parent_id,sort_order,is_active,created_at) values
                    (1,'Visible','visible',null,0,true,current_timestamp),
                    (2,'Hidden','hidden',null,0,false,current_timestamp),
                    (3,'Child','child',2,0,true,current_timestamp)
                    """).executeUpdate();
            for (int i=1; i<=4; i++) {
                session.createNativeMutationQuery("""
                        insert into products (public_id,sku,name,name_kh,slug,category_id,cost_price,
                            sell_price,quantity,min_stock,unit,is_active,created_at)
                        values (:id,:sku,'Silver Oak','ម៉ាស៊ីនកិនគ្រាប់',:slug,:category,1,2,1,1,'pcs',:active,current_timestamp)
                        """).setParameter("id",UUID.randomUUID()).setParameter("sku","SO"+i)
                        .setParameter("slug","oak-"+i).setParameter("category",i==4?1:i)
                        .setParameter("active",i!=4).executeUpdate();
            }
            for (String query : new String[]{"Silver Oak", "តើម៉ាស៊ីនកិនគ្រាប់មានធានាទេ", "SO1 SO2 SO3 SO4"}) {
                var rows = session.createQuery(hql, PublicProductAlias.class)
                        .setParameterList("phrases", PublicProductAliasService.phrases(query))
                        .setMaxResults(101).getResultList();
                assertThat(rows).extracting(PublicProductAlias::sku).containsExactly("SO1");
            }
            tx.rollback();
        }
    }
}
