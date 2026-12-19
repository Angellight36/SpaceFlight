# Physical hierarchy and constraint solving

## Findings and implementation handoff

The Stage 4 frame reduced the magnitude of stored positions but could not protect
component offsets when a construction moved far from the planet. A double near
1e18 m has a spacing of 128 m. A component parented to the structural body can
store a meter-scale offset without adding it to that astronomical coordinate.
The old solver rejected this arrangement because it applied changes to each
body's parent-relative state independently. Moving or rotating a physical
parent also moves its descendants in root coordinates. Applying the full
independent correction to both therefore counts the inherited motion twice.
The same issue affects impulses and integration, even without connections.

The coordinate tree and the connection graph remain independent. Removing a
connection does not change a frame's parent. A caller can use
`changeParentID` between steps to preserve the current pose and motion while
separating or reconnecting components. The starter now parents its thrusters
to its structural component and its structural component to the planet.
The translating frame and its special force correction have been removed.

## Mathematics and execution order

Let a parent frame have inertial origin acceleration A, angular velocity w
and angular acceleration a. For a child center of mass at parent-local r with
relative velocity v, write J(x,y)=(-y,x). Its inertial acceleration is

    A + R (r'' + 2 w J v + a J r - w² r).

Consequently the parent-relative acceleration is

    R^-1 (F/m - A) - 2 w J v - a J r + w² r.

The relative angular acceleration is the body's torque divided by its inertia
minus the parent's inertial angular acceleration. A body's origin and center
of mass may differ. The solver converts their velocities and accelerations
using the rotated center offset, angular velocity and angular acceleration.
These calculations live in the solvers and `FrameDynamics`, outside
`PhysicalBody`.

Each substep retains the following order.

1. Clear/prepare universe forces, generate component forces and accumulate
   pairwise gravity. Gravity and collision detection resolve nearby bodies
   through their common hierarchy branches.
2. `ConnectionSolver.updateForces` groups the connection graph into temporary
   islands. `ConstraintGeometry` measures endpoint differences between the
   two bodies directly, rotates them into common solver axes, and computes
   point acceleration from physical force, torque and absolute angular
   velocity. It avoids subtracting root-space endpoint positions.
3. `PhysicsSolver.integrateForces` predicts parent-relative velocity using
   the parent-motion terms above. It records the expected inertial velocity
   and the prepared velocity for parented bodies.
4. `RigidBodyResponseSolver.resolveRequestedImpulses` applies requested
   impulses and projects connection velocities.
5. `PhysicsSolver.integrateMotion` advances poses, including the impulse
   changes. It reconciles relative positions and inertial velocities in
   parent-first order. Relative positions are measured against the nearest
   physical ancestor, retaining small offsets. Velocities account for the
   actual impulses applied between the two integration phases.
6. The response solver detects contacts and solves contact and connection
   impulses together. It iterates pose corrections, checks connection gaps,
   then projects velocities without restitution.

Both solvers use the mobility matrix J M^-1 J^T and the existing symmetric
eigensolve. Point connections constrain translation at a point and permit
rotation. Multiple points and closed loops add redundant rows. The rank
cutoff uses matrix scale and dimension-scaled floating-point roundoff.
Consistency checks retain an absolute tolerance in the units of the
quantity being solved and a roundoff allowance relative to the right-hand
side. Incompatible acceleration systems are rejected. A bounded pose solve
reports unresolved connection gaps rather than silently accepting them.

`BodyChanges` applies independent solver corrections in parent-first order.
For a corrected ancestor, a descendant would inherit its translation and
rotation about the ancestor's center of mass. The helper subtracts that
inherited change before writing the descendant's local state. Velocity
corrections similarly account for the ancestor's linear and angular velocity
changes. Unconnected descendants are included so a coordinate relationship
does not accidentally become a physical attachment.

## Files and lifecycle

- `PhysicsSolver` owns force and motion integration and its substep state.
- `FrameDynamics` resolves orientation and force-derived inertial derivatives
  along the parent chain without composing large translations.
- `ConstraintGeometry` measures pair differences and point accelerations.
- `ConnectionSolver` owns continuous reactions and standalone constraint
  projection. `RigidBodyResponseSolver` owns impulses and contact/pose response.
- `BodyChanges` commits corrections to local body states. Temporary islands
  and snapshots are discarded after each solve.
- `StarterSpawner` initializes the beam relative to the rotating planet and
  places thrusters in beam coordinates. Server ownership and packets are
  unchanged.

## Precision, cost and remaining limits

Stored coordinates still have finite precision. A distant top-level body's
absolute position can lose sub-ULP movement, and root-space presentation
can lose fine detail. Local attachment coordinates remain representable.
An integer-plus-double format could improve large absolute positions, but
does not remove redundant constraints or parent-motion accounting. It is
unnecessary for the local attachment requirement.

The direct path remains for bodies parented to a stationary root. Parented
bodies require hierarchy traversal, relative snapshots and parent-first
reconciliation. Constraint matrices remain dense and cubic in the number of
constraint axes. No persistent assembly or spatial partition was added.

Regression coverage includes nested translating and rotating bodies,
center-of-mass offsets, rigid and articulated joints, redundant loops,
collision impulses, separation/reconnection, distant coordinates and
independent multiplayer controls. The 24-second closed-loop test samples
attachment drift. The isolated rotating test compares momentum at two
timesteps. Angular momentum has finite-step error and converges as the
interval is reduced. The existing contact-model investigations remain
deferred.

On the development machine, the nested 0.1-second test measured a linear
momentum error of 1.14e-14 kg m/s and angular momentum errors of 1.73e-4 and
8.67e-5 kg m²/s at 100 and 200 steps respectively. The 24-second loop
sampled a maximum gap of 8.47e-9 m. The sustained thrust test compares
2,400 and 240 steps over two seconds. These are regression measurements
for the specified fixtures.
