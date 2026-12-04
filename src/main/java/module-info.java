import com.guicedee.activitymaster.fsdm.client.services.systems.IMasterSystem;
import com.guicedee.activitymaster.sessions.SessionMasterSystem;
import com.guicedee.activitymaster.sessions.implementations.SessionMasterBinder;
import com.guicedee.activitymaster.sessions.implementations.SessionsModuleInclusion;
import com.guicedee.client.services.lifecycle.IGuiceModule;
import com.guicedee.client.services.config.IGuiceScanModuleInclusions;

module com.guicedee.activitymaster.sessions {
    requires static com.guicedee.nativeimage;
    requires com.guicedee.jsonrepresentation;

    exports com.guicedee.activitymaster.sessions.services;
    exports com.guicedee.activitymaster.sessions.services.classifications;
    exports com.guicedee.activitymaster.sessions.services.dto;

    requires org.json;
    requires org.mapstruct;
    requires com.guicedee.activitymaster.profiles;
    requires cache.annotations.ri.guice;
    requires java.sql;
    requires static lombok;
    requires com.guicedee.activitymaster.fsdm;

    // requires net.sf.uadetector.core;
    requires transitive com.guicedee.activitymaster.fsdm.client;

    provides com.guicedee.activitymaster.fsdm.client.services.systems.ISystemUpdate with
            com.guicedee.activitymaster.sessions.implementations.updates.SessionMasterInstall;
    provides IMasterSystem with
            SessionMasterSystem;
    provides IGuiceModule with
            SessionMasterBinder;
    provides IGuiceScanModuleInclusions with
            SessionsModuleInclusion;
    // provides IOnCallScopeExit with CallScopeOnExitSessionPersist;

    exports com.guicedee.activitymaster.sessions;

    opens com.guicedee.activitymaster.sessions to
            com.google.guice,
            tools.jackson.databind;
    opens com.guicedee.activitymaster.sessions.services.dto to
            com.google.guice,
            tools.jackson.databind;

    exports com.guicedee.activitymaster.sessions.implementations;

    opens com.guicedee.activitymaster.sessions.implementations to
            com.google.guice;

    exports com.guicedee.activitymaster.sessions.implementations.providers;

    opens com.guicedee.activitymaster.sessions.implementations.providers to
            com.google.guice;

    exports com.guicedee.activitymaster.sessions.implementations.updates to
            com.google.guice;

    opens com.guicedee.activitymaster.sessions.implementations.updates to
            com.google.guice;
    opens com.guicedee.activitymaster.sessions.services to
            com.google.guice;

    provides com.guicedee.nativeimage.GuiceNativeConfiguration with
            com.guicedee.activitymaster.sessions.nativeimage.SessionMasterNativeInterception;
}
