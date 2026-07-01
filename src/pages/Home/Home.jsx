import { Link } from 'react-router-dom'
import { ThemeToggle } from '../../components/ThemeToggle/ThemeToggle'
import styles from './Home.module.css'

export function Home() {
  return (
    <div className={styles.container}>
      <div className={styles.header}>
        <ThemeToggle />
      </div>
      <div className={styles.hero}>
        <h1 className={styles.title}>Bienvenue</h1>
        <p className={styles.subtitle}>
          Votre application est prête.
        </p>
      </div>
      <div className={styles.features}>
        <div className={styles.feature}>
          <div className={styles.featureIcon}>⚡</div>
          <h3 className={styles.featureTitle}>Rapide</h3>
          <p className={styles.featureText}>Application légère et performante</p>
        </div>
        <div className={styles.feature}>
          <div className={styles.featureIcon}>📱</div>
          <h3 className={styles.featureTitle}>Android</h3>
          <p className={styles.featureText}>Installable en APK natif</p>
        </div>
        <div className={styles.feature}>
          <div className={styles.featureIcon}>🌙</div>
          <h3 className={styles.featureTitle}>Thème</h3>
          <p className={styles.featureText}>Mode clair et sombre</p>
        </div>
      </div>
      <Link to="/about" className={styles.link}>En savoir plus →</Link>
    </div>
  )
}
