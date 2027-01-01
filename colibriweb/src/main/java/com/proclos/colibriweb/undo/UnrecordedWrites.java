/*
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; version 2 of the License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301  USA
 */

package com.proclos.colibriweb.undo;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.hibernate.Interceptor;
import org.hibernate.collection.spi.PersistentCollection;
import org.hibernate.type.Type;

import com.proclos.colibriweb.entity.IBaseEntity;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.olap.ManagedDimension;

import io.quarkus.arc.profile.IfBuildProfile;
import io.quarkus.hibernate.orm.PersistenceUnitExtension;
import io.quarkus.runtime.LaunchMode;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Status;
import jakarta.transaction.Synchronization;
import jakarta.transaction.TransactionSynchronizationRegistry;

/**
 * Finds writes that {@link UndoRecorder} was not told of, in dev mode and the application tests only: a user's change of an
 * object with undo that no {@code touch} announced before Hibernate wrote it, or no {@code created} reported by the commit. In
 * a test the write fails, in dev mode it is logged as an error. It records nothing itself, and it doesn't see SQL
 * statements ({@code executeUpdate}).
 */
@ApplicationScoped
@PersistenceUnitExtension
@IfBuildProfile(anyOf = { "dev", "test" })
public class UnrecordedWrites implements Interceptor {

	private static final Logger log = LogManager.getLogger(UnrecordedWrites.class);

	/** What every save sets, whether or not it changes the object. */
	private static final Set<String> BOOKKEEPING = Set.of("version", "creationDate", "modificationDate", "creator", "modificator");

	@Inject
	TransactionSynchronizationRegistry transactions;

	/** The new entities of a transaction: what they belong to may be set after the persist, and {@code created} comes after it. */
	private static final class Added {
		final Set<Object> entities = Collections.newSetFromMap(new IdentityHashMap<>());
	}

	private Added added() {
		if (transactions.getTransactionStatus() != Status.STATUS_ACTIVE) {
			return null;
		}
		if (transactions.getResource(UnrecordedWrites.class) instanceof Added a) {
			return a;
		}
		Added a = new Added();
		transactions.putResource(UnrecordedWrites.class, a);
		transactions.registerInterposedSynchronization(new Synchronization() { // Hibernate's own hook only logs what is thrown in it
			@Override
			public void beforeCompletion() {
				checkCreated(a);
			}

			@Override
			public void afterCompletion(int status) {
				// nothing to do
			}
		});
		return a;
	}

	@Override
	public boolean onPersist(Object entity, Object id, Object[] state, String[] names, Type[] types) {
		Added a = added();
		if (a != null) {
			a.entities.add(entity);
		}
		return false;
	}

	@Override
	public boolean onFlushDirty(Object entity, Object id, Object[] now, Object[] before, String[] names, Type[] types) {
		Added a = added();
		if (a == null || a.entities.contains(entity)) {
			return false;
		}
		for (int i = 0; i < names.length; i++) {
			if (!BOOKKEEPING.contains(names[i]) && (before == null || !types[i].isCollectionType() && !Objects.deepEquals(now[i], before[i]))) {
				check(entity, "changed (" + names[i] + ")");
				break;
			}
		}
		return false;
	}

	@Override
	public void onRemove(Object entity, Object id, Object[] state, String[] names, Type[] types) {
		Added a = added();
		if (a != null && !a.entities.remove(entity)) {
			check(entity, "deleted");
		}
	}

	@Override
	public void onCollectionUpdate(Object collection, Object key) {
		if (collection instanceof PersistentCollection<?> c && c.getRole() != null && c.getRole().endsWith(".viewerGroups") && added() != null
				&& !added().entities.contains(c.getOwner())) {
			check(c.getOwner(), "given other groups");
		}
	}

	/** A new part must find its object recorded, unless that is new too: after the flush the state before is gone. */
	@Override
	public void preFlush(Iterator<Object> entities) {
		Added a = added();
		if (a != null) {
			List<Object> all = List.copyOf(a.entities);
			Set<ObjectType.Ref> created = all.stream().filter(e -> !ObjectType.isPart(e)).map(ObjectType::of).filter(Objects::nonNull).collect(Collectors.toSet());
			for (Object entity : all) {
				if (ObjectType.isPart(entity) && !created.contains(ObjectType.of(entity))) {
					check(entity, "added to its object");
				}
			}
		}
	}

	private static void checkCreated(Added a) {
		for (Object entity : List.copyOf(a.entities)) {
			// never recorded: a dimension mirrors one of the OLAP database, a new project is deleted instead (UndoRecorder.write)
			if (!(entity instanceof ManagedDimension) && !(entity instanceof Project)) {
				check(entity, "created");
			}
		}
	}

	private static void check(Object entity, String done) {
		if (Boolean.FALSE.equals(UndoRecorder.knows(entity))) {
			String message = entity.getClass().getSimpleName() + " " + (entity instanceof IBaseEntity e ? e.getId() : "") + " was " + done
					+ " without a call of UndoRecorder: the change can't be taken back";
			IllegalStateException missing = new IllegalStateException(message);
			log.error(message, missing);
			if (LaunchMode.current() == LaunchMode.TEST) {
				throw missing;
			}
		}
	}
}
