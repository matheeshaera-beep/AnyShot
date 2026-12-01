//! Frame-rate-independent RK4 damped harmonic spring physics engine for 120Hz–240Hz animations.
//!
//! Unlike keyframe/tween animations that snap or stall when interrupted mid-flight, every
//! `Spring1D` and `Spring2D` carries continuous position + velocity across target changes.

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct SpringConfig {
    /// Spring stiffness `k` (higher = snappier).
    pub stiffness: f32,
    /// Damping ratio `zeta` (`< 1.0` underdamped bouncy, `1.0` critically damped, `> 1.0` overdamped).
    pub damping_ratio: f32,
    pub epsilon: f32,
}

impl SpringConfig {
    /// Expressive fast spatial spring (Zenith-inspired tactile tap & pill snap).
    pub const EXPRESSIVE_FAST: Self = Self {
        stiffness: 760.0,
        damping_ratio: 0.68,
        epsilon: 0.0005,
    };

    /// Expressive default spatial spring (tab indicator, card reveal, HUD dock expand).
    pub const EXPRESSIVE_DEFAULT: Self = Self {
        stiffness: 440.0,
        damping_ratio: 0.76,
        epsilon: 0.0005,
    };

    /// Silky critically-damped modal / drawer transition (zero overshoot).
    pub const SILKY_MODAL: Self = Self {
        stiffness: 360.0,
        damping_ratio: 0.96,
        epsilon: 0.0005,
    };

    /// Critically damped color / opacity blend.
    pub const COLOR: Self = Self {
        stiffness: 620.0,
        damping_ratio: 1.0,
        epsilon: 0.001,
    };

    #[inline]
    fn damping_coefficient(self) -> f32 {
        2.0 * self.damping_ratio * self.stiffness.sqrt()
    }
}

#[derive(Debug, Clone, Copy)]
pub struct Spring1D {
    pub value: f32,
    pub velocity: f32,
    pub target: f32,
    pub config: SpringConfig,
}

impl Spring1D {
    #[inline]
    pub const fn new(initial: f32, config: SpringConfig) -> Self {
        Self {
            value: initial,
            velocity: 0.0,
            target: initial,
            config,
        }
    }

    #[inline]
    pub fn set_target(&mut self, target: f32) {
        self.target = target;
    }

    #[inline]
    pub fn impulse(&mut self, delta_velocity: f32) {
        self.velocity += delta_velocity;
    }

    /// Advances the spring by `dt` seconds using 4th-order Runge-Kutta (RK4) integration.
    /// Returns `true` if still animating (repaint required).
    pub fn step(&mut self, dt: f32) -> bool {
        // Clamp dt to prevent numerical blow-up after OS suspend or slow frame
        let dt = dt.clamp(1.0 / 480.0, 1.0 / 24.0);
        let k = self.config.stiffness;
        let c = self.config.damping_coefficient();
        let target = self.target;

        let accel = |x: f32, v: f32| -> f32 { -k * (x - target) - c * v };

        // RK4 substep
        let x1 = self.value;
        let v1 = self.velocity;
        let a1 = accel(x1, v1);

        let x2 = x1 + 0.5 * v1 * dt;
        let v2 = v1 + 0.5 * a1 * dt;
        let a2 = accel(x2, v2);

        let x3 = x1 + 0.5 * v2 * dt;
        let v3 = v1 + 0.5 * a2 * dt;
        let a3 = accel(x3, v3);

        let x4 = x1 + v3 * dt;
        let v4 = v1 + a3 * dt;
        let a4 = accel(x4, v4);

        self.value += (dt / 6.0) * (v1 + 2.0 * v2 + 2.0 * v3 + v4);
        self.velocity += (dt / 6.0) * (a1 + 2.0 * a2 + 2.0 * a3 + a4);

        if (self.value - self.target).abs() < self.config.epsilon
            && self.velocity.abs() < self.config.epsilon * 20.0
        {
            self.value = self.target;
            self.velocity = 0.0;
            false
        } else {
            true
        }
    }

    #[inline]
    pub fn is_settled(&self) -> bool {
        (self.value - self.target).abs() < self.config.epsilon
            && self.velocity.abs() < self.config.epsilon * 20.0
    }
}

#[derive(Debug, Clone, Copy)]
pub struct Spring2D {
    pub x: Spring1D,
    pub y: Spring1D,
}

impl Spring2D {
    #[inline]
    pub const fn new(x: f32, y: f32, config: SpringConfig) -> Self {
        Self {
            x: Spring1D::new(x, config),
            y: Spring1D::new(y, config),
        }
    }

    #[inline]
    pub fn set_target(&mut self, tx: f32, ty: f32) {
        self.x.set_target(tx);
        self.y.set_target(ty);
    }

    #[inline]
    pub fn step(&mut self, dt: f32) -> bool {
        let ax = self.x.step(dt);
        let ay = self.y.step(dt);
        ax || ay
    }
}

/// iOS/Android-grade asymptotic rubber-band resistance for overscroll and HUD edge drag.
#[inline]
pub fn rubber_band(offset: f32, dimension: f32, coefficient: f32) -> f32 {
    let dim = dimension.max(1.0);
    let abs = offset.abs();
    let damped = (1.0 - (1.0 / ((abs * coefficient / dim) + 1.0))) * dim;
    damped.copysign(offset)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn spring_converges_smoothly_at_120hz() {
        let mut s = Spring1D::new(0.0, SpringConfig::EXPRESSIVE_DEFAULT);
        s.set_target(1.0);
        let mut steps = 0;
        while s.step(1.0 / 120.0) && steps < 600 {
            steps += 1;
        }
        assert!(s.is_settled());
        assert!((s.value - 1.0).abs() < 0.001);
        assert!(steps < 180, "expected convergence under 1.5s, took {steps} frames");
    }
}
