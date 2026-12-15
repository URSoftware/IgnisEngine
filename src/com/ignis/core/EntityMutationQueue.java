package com.ignis.core;

import com.fxutilities.fxevents.core.GameSignalBus;
import com.fxutilities.fxevents.core.SceneSignalDispatcher;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Gerencia a lista viva de entidades e a fronteira deterministica de mutacoes
 * durante {@link Game#tick()}.
 *
 * <p>Reutiliza o buffer de iteracao entre ticks estaveis (zero alocacoes por frame
 * sem spawn/despawn) e garante limpeza unica ({@code onDetach} + expurgo de sinais)
 * quando uma entidade e destruida.</p>
 */
final class EntityMutationQueue {

    // Game.getEntities() e moveEntityToIndex expoem liveEntities para leitores concorrentes
    // e callers legados; por isso as mutacoes invalidam tickBufferDirty diretamente.
    private final CopyOnWriteArrayList<GameObject> liveEntities = new CopyOnWriteArrayList<>() {
        @Override
        public boolean add(GameObject e) {
            tickBufferDirty = true;
            return super.add(e);
        }

        @Override
        public void add(int index, GameObject element) {
            tickBufferDirty = true;
            super.add(index, element);
        }

        @Override
        public GameObject set(int index, GameObject element) {
            tickBufferDirty = true;
            return super.set(index, element);
        }

        @Override
        public boolean remove(Object o) {
            tickBufferDirty = true;
            return super.remove(o);
        }

        @Override
        public GameObject remove(int index) {
            tickBufferDirty = true;
            return super.remove(index);
        }

        @Override
        public void clear() {
            tickBufferDirty = true;
            super.clear();
        }

        @Override
        public boolean addAll(Collection<? extends GameObject> c) {
            tickBufferDirty = true;
            return super.addAll(c);
        }

        @Override
        public boolean removeAll(Collection<?> c) {
            tickBufferDirty = true;
            return super.removeAll(c);
        }

        @Override
        public boolean retainAll(Collection<?> c) {
            tickBufferDirty = true;
            return super.retainAll(c);
        }
    };
    private final List<GameObject> tickBuffer = new ArrayList<>();
    private final List<GameObject> pendingAdds = new ArrayList<>();
    private final Set<GameObject> pendingRemovals = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<GameObject> retiredEntities = Collections.newSetFromMap(new IdentityHashMap<>());

    private volatile boolean tickBufferDirty = true;
    private boolean updating;

    CopyOnWriteArrayList<GameObject> liveList() {
        return liveEntities;
    }

    List<GameObject> beginTick() {
        updating = true;
        if (tickBufferDirty) {
            tickBuffer.clear();
            tickBuffer.addAll(liveEntities);
            tickBufferDirty = false;
        }
        return tickBuffer;
    }

    void commitTick() {
        updating = false;
        if (!pendingRemovals.isEmpty()) {
            liveEntities.removeAll(pendingRemovals);
            pendingRemovals.clear();
            tickBufferDirty = true;
        }
        if (!pendingAdds.isEmpty()) {
            liveEntities.addAll(pendingAdds);
            pendingAdds.clear();
            tickBufferDirty = true;
        }
    }

    boolean isUpdating() {
        return updating;
    }

    boolean isRemovedThisTick(GameObject entity) {
        return pendingRemovals.contains(entity);
    }

    void add(GameObject entity) {
        if (entity == null) {
            return;
        }
        retiredEntities.remove(entity);
        if (updating) {
            if (!pendingAdds.contains(entity)) {
                pendingAdds.add(entity);
            }
            return;
        }
        if (!liveEntities.contains(entity)) {
            liveEntities.add(entity);
            tickBufferDirty = true;
        }
    }

    boolean remove(GameObject entity, Game owner) {
        if (entity == null) {
            return false;
        }
        if (updating) {
            boolean wasPendingAdd = pendingAdds.remove(entity);
            boolean existsInLive = liveEntities.contains(entity) && !pendingRemovals.contains(entity);
            if (!wasPendingAdd && !existsInLive) {
                return false;
            }
            if (existsInLive) {
                pendingRemovals.add(entity);
            }
            retireEntityOnce(entity, owner);
            return true;
        }
        boolean removed = liveEntities.remove(entity) || pendingAdds.remove(entity);
        if (!removed) {
            return false;
        }
        tickBufferDirty = true;
        retireEntityOnce(entity, owner);
        return true;
    }

    void replaceAll(Collection<GameObject> orderedEntities) {
        liveEntities.clear();
        pendingAdds.clear();
        pendingRemovals.clear();
        retiredEntities.clear();
        if (orderedEntities != null) {
            for (GameObject entity : orderedEntities) {
                if (entity != null && !liveEntities.contains(entity)) {
                    liveEntities.add(entity);
                }
            }
        }
        tickBufferDirty = true;
    }

    void clear(Game owner) {
        List<GameObject> departing = new ArrayList<>(liveEntities.size() + pendingAdds.size());
        departing.addAll(liveEntities);
        departing.addAll(pendingAdds);
        for (GameObject entity : departing) {
            retireEntityOnce(entity, owner);
        }
        liveEntities.clear();
        pendingAdds.clear();
        if (updating) {
            pendingRemovals.addAll(departing);
        } else {
            pendingRemovals.clear();
        }
        tickBufferDirty = true;
    }

    /**
     * Executa {@code onDetach()} em todos os componentes (nativos e scripts) e
     * limpa conexoes de eventos exatamente uma vez por destruicao de entidade.
     */
    void retireEntityOnce(GameObject entity, Game owner) {
        if (entity == null || !retiredEntities.add(entity)) {
            return;
        }
        for (Component comp : new ArrayList<>(entity.getComponents())) {
            comp.onDetach();
        }
        if (owner == null) {
            return;
        }
        SceneSignalDispatcher sceneDispatcher = owner.getSceneDispatcher();
        if (sceneDispatcher != null && entity.getId() != null) {
            sceneDispatcher.purgeEntityConnections(entity.getId());
        }
        GameSignalBus signalBus = owner.getSignalBus();
        if (signalBus != null) {
            for (Component comp : new ArrayList<>(entity.getComponents())) {
                if (comp instanceof IgnisScript) {
                    signalBus.disconnectAllForInstance(comp);
                }
            }
        }
    }

    Set<GameObject> snapshotLiveSet() {
        return new HashSet<>(liveEntities);
    }
}
