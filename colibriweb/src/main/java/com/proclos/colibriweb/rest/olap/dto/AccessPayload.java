package com.proclos.colibriweb.rest.olap.dto;

import java.util.List;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Who sees a project, view or dashboard: its viewer groups and, for a dashboard, its group resolver. On PUT the given fields
 * replace the stored ones and omitted fields stay; on PATCH addGroups/removeGroups change the list (and a given groupResolver
 * replaces the stored one).
 */
@Schema(name = "OlapAccess", description = "Viewer groups by name (active groups only), and for a dashboard its group resolver.")
@JsonInclude(JsonInclude.Include.NON_NULL)
public class AccessPayload {

    @Schema(description = "The viewer groups (names, sorted). PUT: replaces the list; [] removes every group.")
    public List<String> viewerGroups;

    @Schema(description = "Dashboards only: a regular expression on portal group names, searched anywhere in the name and ignoring "
            + "case; every matching group sees the dashboard in the portal. \".\" = all groups, \"^Name$\" = exactly one. "
            + "\"\" removes it. Refused (400): an invalid expression, or one that matches every group by accident (an empty "
            + "alternative such as a trailing '|').")
    public String groupResolver;

    @Schema(description = "Dashboards only, read only: the active groups the group resolver matches.", readOnly = true)
    public List<String> resolverGroups;

    @Schema(description = "PATCH: groups to add (already present: no change).", writeOnly = true)
    public List<String> addGroups;

    @Schema(description = "PATCH: groups to remove (not present: no change).", writeOnly = true)
    public List<String> removeGroups;
}
