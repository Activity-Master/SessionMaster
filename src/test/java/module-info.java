import com.guicedee.client.services.lifecycle.IGuiceModule;

open module activity.master.sessions.tests {
    requires com.guicedee.jsonrepresentation;
    requires transitive com.entityassist;
    requires transitive com.guicedee.persistence;
    requires org.junit.jupiter.api;
    requires java.sql;
    requires org.postgresql.jdbc;
    requires org.mockito;
    requires tools.jackson.databind;
    requires com.guicedee.client;
    requires io.vertx.core;
    requires jakarta.xml.bind;
    requires jakarta.persistence;
    requires jakarta.validation;
    requires transitive org.hibernate.reactive;
    requires io.smallrye.mutiny;
    requires com.google.guice;
    requires static lombok;
    requires org.testcontainers;
    requires io.vertx.sql.client.pg;
    requires com.guicedee.activitymaster.fsdm;
    requires com.guicedee.activitymaster.fsdm.client;
    requires com.guicedee.activitymaster.profiles;
    requires com.guicedee.activitymaster.sessions;

    provides IGuiceModule with
            com.guicedee.activitymaster.sessions.test.PostgreSQLTestDBModule;
}
