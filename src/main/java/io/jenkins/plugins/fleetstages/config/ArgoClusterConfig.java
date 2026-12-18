package io.jenkins.plugins.fleetstages.config;

import com.cloudbees.plugins.credentials.CredentialsMatchers;
import com.cloudbees.plugins.credentials.CredentialsProvider;
import com.cloudbees.plugins.credentials.common.StandardListBoxModel;
import com.cloudbees.plugins.credentials.domains.DomainRequirement;
import edu.umd.cs.findbugs.annotations.NonNull;
import hudson.Extension;
import hudson.model.AbstractDescribableImpl;
import hudson.model.Descriptor;
import hudson.model.Item;
import hudson.security.ACL;
import hudson.util.FormValidation;
import hudson.util.ListBoxModel;
import io.jenkins.plugins.fleetstages.service.ArgoCdService;
import io.jenkins.plugins.fleetstages.service.ArgoHttpSupport;
import java.util.Collections;
import jenkins.model.Jenkins;
import org.jenkinsci.plugins.plaincredentials.StringCredentials;
import org.kohsuke.stapler.AncestorInPath;
import org.kohsuke.stapler.DataBoundConstructor;
import org.kohsuke.stapler.DataBoundSetter;
import org.kohsuke.stapler.QueryParameter;
import org.kohsuke.stapler.verb.POST;

/**
 * Argo CD cluster connection settings keyed by exact {@code env.FLEET_ARGOCD_CLUSTER}.
 */
public class ArgoClusterConfig extends AbstractDescribableImpl<ArgoClusterConfig> {

    private String clusterName;
    private transient String envName;
    private String serverUrl;
    private String credentialsId;
    private boolean ignoreTls;
    private String caCertificatePem;

    @DataBoundConstructor
    public ArgoClusterConfig(String clusterName, String serverUrl, String credentialsId, boolean ignoreTls) {
        this.clusterName = trimOrEmpty(clusterName);
        this.serverUrl = normalizeUrl(serverUrl);
        this.credentialsId = trimOrEmpty(credentialsId);
        this.ignoreTls = ignoreTls;
    }

    private Object readResolve() {
        if ((clusterName == null || clusterName.isBlank()) && envName != null && !envName.isBlank()) {
            clusterName = trimOrEmpty(envName);
        }
        return this;
    }

    public String getClusterName() {
        return clusterName;
    }

    public void setClusterName(String clusterName) {
        this.clusterName = trimOrEmpty(clusterName);
    }

    public String getServerUrl() {
        return serverUrl;
    }

    public void setServerUrl(String serverUrl) {
        this.serverUrl = normalizeUrl(serverUrl);
    }

    public String getCredentialsId() {
        return credentialsId;
    }

    public void setCredentialsId(String credentialsId) {
        this.credentialsId = trimOrEmpty(credentialsId);
    }

    public boolean isIgnoreTls() {
        return ignoreTls;
    }

    public void setIgnoreTls(boolean ignoreTls) {
        this.ignoreTls = ignoreTls;
    }

    public String getCaCertificatePem() {
        return caCertificatePem != null ? caCertificatePem : "";
    }

    @DataBoundSetter
    public void setCaCertificatePem(String caCertificatePem) {
        this.caCertificatePem = trimOrEmpty(caCertificatePem);
    }

    private static String trimOrEmpty(String value) {
        return value != null ? value.trim() : "";
    }

    private static String normalizeUrl(String raw) {
        String trimmed = trimOrEmpty(raw);
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    @Extension
    public static class DescriptorImpl extends Descriptor<ArgoClusterConfig> {

        @NonNull
        @Override
        public String getDisplayName() {
            return "Argo CD Cluster";
        }

        public ListBoxModel doFillCredentialsIdItems(
                @AncestorInPath Item item, @QueryParameter String credentialsId) {
            StandardListBoxModel result = new StandardListBoxModel();
            if (item == null) {
                if (!Jenkins.get().hasPermission(Jenkins.ADMINISTER)) {
                    return result.includeCurrentValue(credentialsId);
                }
            } else if (!item.hasPermission(Item.EXTENDED_READ)
                    && !item.hasPermission(CredentialsProvider.USE_ITEM)) {
                return result.includeCurrentValue(credentialsId);
            }
            result.includeEmptyValue();
            if (item != null) {
                result.includeMatchingAs(
                        ACL.SYSTEM2,
                        item,
                        StringCredentials.class,
                        Collections.<DomainRequirement>emptyList(),
                        CredentialsMatchers.instanceOf(StringCredentials.class));
            } else {
                result.includeMatchingAs(
                        ACL.SYSTEM2,
                        Jenkins.get(),
                        StringCredentials.class,
                        Collections.<DomainRequirement>emptyList(),
                        CredentialsMatchers.instanceOf(StringCredentials.class));
            }
            return result.includeCurrentValue(credentialsId);
        }

        public FormValidation doCheckServerUrl(@QueryParameter String value) {
            String err = ArgoHttpSupport.validateServerUrl(value);
            return err != null ? FormValidation.error(err) : FormValidation.ok();
        }

        public FormValidation doCheckCaCertificatePem(@QueryParameter String value) {
            String err = ArgoHttpSupport.validateCaCertificatePem(value);
            return err != null ? FormValidation.error(err) : FormValidation.ok();
        }

        @POST
        public FormValidation doTestConnection(
                @QueryParameter String serverUrl,
                @QueryParameter String credentialsId,
                @QueryParameter boolean ignoreTls,
                @QueryParameter String caCertificatePem) {
            Jenkins.get().checkPermission(Jenkins.ADMINISTER);
            return ArgoCdService.testConnection(serverUrl, credentialsId, ignoreTls, caCertificatePem);
        }
    }
}
