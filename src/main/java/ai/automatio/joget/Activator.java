package ai.automatio.joget;

import org.osgi.framework.BundleActivator;
import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceRegistration;

public class Activator implements BundleActivator {

    private ServiceRegistration<?> registration;

    @Override
    public void start(BundleContext context) {
        registration = context.registerService(AutomatioTool.class.getName(), new AutomatioTool(), null);
    }

    @Override
    public void stop(BundleContext context) {
        registration.unregister();
    }
}
